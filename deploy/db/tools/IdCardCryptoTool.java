import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 证件号加密运维工具（P0-3）：列宽检查 / 明文迁移 / 换钥重加密 / 健康核验，四合一。
 *
 * <p><b>为什么不是 .sql</b>：仓库规则「任何 .sql 一律不入库」（.gitignore 全局兜底，SQL 暂不公开），
 * 而 AES-256-GCM 需要的 IV/Tag 在 SQL 里做不出来。所以把 DDL 与数据迁移都写成单个 Java 文件，
 * 放 deploy/ 白名单下随仓库分发，新环境部署时跑这一个文件即可，不依赖任何外部 SQL 脚本。</p>
 *
 * <p>算法与 itxinfei-logistics-common 的 ConfigCrypto/IdCardCipher 完全一致：
 * SHA-256(rawKey) 派生 AES 密钥，IV 12 字节 + 密文 + 16 字节 Tag，整体 Base64，前缀 {@code idenc:}。
 * 若两边算法改动，本工具必须同步改，否则运维侧算出的密文服务端解不开。</p>
 *
 * <p>用法（JDK 25 支持单文件直接运行，只需把 mysql-connector-j 放进 -cp）：</p>
 * <pre>
 * java -cp mysql-connector-j.jar IdCardCryptoTool.java &lt;jdbcUrl&gt; &lt;user&gt; &lt;pass&gt; &lt;mode&gt; [key] [newKey]
 *
 *   mode = verify &lt;key&gt;          核验：统计明文/密文条数，逐条尝试解密，报告不可解条数（不改数据）
 *   mode = widen                 幂等加宽 member_info.id_card_no 到 varchar(255)（密文 70 字符，原 varchar(20) 装不下）
 *   mode = migrate &lt;key&gt;         明文 → 密文（幂等，已加密的不动）
 *   mode = rekey &lt;oldKey&gt; &lt;newKey&gt;  换主密钥：用旧钥解密、新钥加密，逐条重写（换钥唯一正确姿势）
 * </pre>
 *
 * <p><b>换钥纪律</b>：先停机或只读窗口执行 rekey，跑完立刻用 verify &lt;newKey&gt; 复核，
 * 再把服务端 xinfei.idcard.crypto-key 切成新钥。顺序反了会造成「服务用新钥解旧密文」——全部读不出。</p>
 */
public class IdCardCryptoTool {

    private static final String PREFIX = "idenc:";
    private static final int TARGET_LENGTH = 255;
    private static final String COLUMN = "id_card_no";
    private static final String TABLE = "member_info";
    private static final SecureRandom RANDOM = new SecureRandom();

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.err.println("用法: java IdCardCryptoTool.java <jdbcUrl> <user> <pass> <mode> [key] [newKey]");
            System.err.println("  mode: verify <key> | widen | migrate <key> | rekey <oldKey> <newKey>");
            System.exit(2);
        }
        String jdbcUrl = args[0];
        String user = args[1];
        String pass = args[2];
        String mode = args[3].toLowerCase();

        try (Connection conn = DriverManager.getConnection(jdbcUrl, user, pass)) {
            conn.setAutoCommit(false);
            switch (mode) {
                case "verify" -> verify(conn, require(args, 4, "verify 需要 <key>"));
                case "widen" -> widen(conn);
                case "migrate" -> migrate(conn, require(args, 4, "migrate 需要 <key>"));
                case "rekey" -> rekey(conn,
                        require(args, 4, "rekey 需要 <oldKey> <newKey>"),
                        require(args, 5, "rekey 需要 <oldKey> <newKey>"));
                default -> {
                    System.err.println("未知 mode: " + mode);
                    System.exit(2);
                }
            }
        }
    }

    private static String require(String[] args, int idx, String usage) {
        if (args.length <= idx || args[idx] == null || args[idx].isBlank()) {
            System.err.println("参数缺失: " + usage);
            System.exit(2);
        }
        return args[idx];
    }

    /** 核验：逐条尝试解密，输出可解/不可解，供换钥前后对照。 */
    private static void verify(Connection conn, String key) throws Exception {
        SecretKeySpec keySpec = deriveKey(key);
        long total = 0, encrypted = 0, plaintext = 0, decryptOk = 0, decryptFail = 0;
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT " + COLUMN + " FROM " + TABLE + " WHERE " + COLUMN + " IS NOT NULL AND " + COLUMN + " <> ''")) {
            while (rs.next()) {
                total++;
                String v = rs.getString(1);
                if (v.startsWith(PREFIX)) {
                    encrypted++;
                    String plain = tryDecrypt(keySpec, v);
                    if (plain != null && (plain.length() == 18 || plain.length() == 15)) {
                        decryptOk++;
                    } else {
                        decryptFail++;
                    }
                } else {
                    plaintext++;
                }
            }
        }
        System.out.printf("[核验] 总数=%d 密文=%d 明文=%d 可解密=%d 不可解密=%d%n",
                total, encrypted, plaintext, decryptOk, decryptFail);
        if (plaintext > 0) {
            System.out.println("[核验] ⚠ 存在明文，请执行 migrate");
        }
        if (decryptFail > 0) {
            System.out.println("[核验] ✗ 有密文无法用当前 key 解开——key 不匹配或数据损坏，切勿切换生产配置");
        }
        if (total > 0 && plaintext == 0 && decryptFail == 0) {
            System.out.println("[核验] ✓ 全部为可解密密文");
        }
    }

    /** 幂等加宽列：已是目标宽度则跳过，避免无谓的表重建。 */
    private static void widen(Connection conn) throws Exception {
        String type = null;
        int maxLen = -1;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COLUMN_TYPE, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, TABLE);
            ps.setString(2, COLUMN);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    type = rs.getString(1);
                    maxLen = rs.getInt(2);
                }
            }
        }
        if (type == null) {
            System.err.println("[加宽] 未找到 " + TABLE + "." + COLUMN + "，检查库名/表名");
            System.exit(1);
        }
        System.out.println("[加宽] 当前类型=" + type);
        if (maxLen >= TARGET_LENGTH) {
            System.out.println("[加宽] 已是 " + maxLen + " 字符，无需变更（幂等跳过）");
            return;
        }
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("ALTER TABLE " + TABLE + " MODIFY COLUMN " + COLUMN + " varchar(" + TARGET_LENGTH + ") "
                    + "DEFAULT NULL COMMENT '身份证号(加密存储, 前缀 idenc:, AES-256-GCM)'");
        }
        conn.commit();
        System.out.println("[加宽] 已扩展至 varchar(" + TARGET_LENGTH + ")");
    }

    /** 明文 → 密文，幂等。 */
    private static void migrate(Connection conn, String key) throws Exception {
        SecretKeySpec keySpec = deriveKey(key);
        List<long[]> ids = new ArrayList<>();
        List<String> plains = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, " + COLUMN + " FROM " + TABLE + " WHERE " + COLUMN + " IS NOT NULL AND " + COLUMN + " <> '' "
                        + "AND " + COLUMN + " NOT LIKE '" + PREFIX + "%' ORDER BY id")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(new long[]{rs.getLong(1)});
                    plains.add(rs.getString(2));
                }
            }
        }
        System.out.println("[迁移] 待加密明文=" + ids.size());
        if (ids.isEmpty()) {
            System.out.println("[迁移] 无明文，无需处理");
            return;
        }
        int done = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE " + TABLE + " SET " + COLUMN + " = ? WHERE id = ?")) {
            for (int i = 0; i < ids.size(); i++) {
                ps.setString(1, encrypt(keySpec, plains.get(i)));
                ps.setLong(2, ids.get(i)[0]);
                done += ps.executeUpdate();
            }
        }
        conn.commit();
        System.out.println("[迁移] 已加密写入=" + done);
        verify(conn, key);
    }

    /** 换钥：旧钥解、新钥加，逐条重写。顺序错会造成服务端读不出，故单独一条命令兜住。 */
    private static void rekey(Connection conn, String oldKey, String newKey) throws Exception {
        if (oldKey.equals(newKey)) {
            System.err.println("[换钥] 新旧 key 相同，拒绝执行");
            System.exit(2);
        }
        SecretKeySpec oldSpec = deriveKey(oldKey);
        SecretKeySpec newSpec = deriveKey(newKey);
        List<long[]> ids = new ArrayList<>();
        List<String> olds = new ArrayList<>();
        List<String> plains = new ArrayList<>();
        int broken = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, " + COLUMN + " FROM " + TABLE + " WHERE " + COLUMN + " LIKE '" + PREFIX + "%' ORDER BY id")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String v = rs.getString(2);
                    String plain = tryDecrypt(oldSpec, v);
                    if (plain == null) {
                        broken++;
                        continue;
                    }
                    ids.add(new long[]{rs.getLong(1)});
                    olds.add(v);
                    plains.add(plain);
                }
            }
        }
        if (broken > 0) {
            System.err.println("[换钥] 有 " + broken + " 条无法用旧 key 解密，已中止（未写任何数据）");
            System.exit(1);
        }
        System.out.println("[换钥] 待重加密=" + ids.size());
        if (ids.isEmpty()) {
            System.out.println("[换钥] 无密文记录，无需处理");
            return;
        }
        int done = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE " + TABLE + " SET " + COLUMN + " = ? WHERE id = ? AND " + COLUMN + " = ?")) {
            for (int i = 0; i < ids.size(); i++) {
                ps.setString(1, encrypt(newSpec, plains.get(i)));
                ps.setLong(2, ids.get(i)[0]);
                ps.setString(3, olds.get(i));
                done += ps.executeUpdate();
            }
        }
        conn.commit();
        System.out.println("[换钥] 已重加密=" + done);
        System.out.println("[换钥] 现在立刻把服务端 xinfei.idcard.crypto-key 切成新 key");
        verify(conn, newKey);
    }

    private static SecretKeySpec deriveKey(String rawKey) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(rawKey.trim().getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(digest, "AES");
    }

    private static String encrypt(SecretKeySpec keySpec, String plain) throws Exception {
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
        byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] combined = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(ct, 0, combined, iv.length, ct.length);
        return PREFIX + Base64.getEncoder().encodeToString(combined);
    }

    private static String tryDecrypt(SecretKeySpec keySpec, String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, combined, 0, 12));
            byte[] pt = cipher.doFinal(combined, 12, combined.length - 12);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
