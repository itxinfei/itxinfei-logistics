package com.itxinfei.logistics.common.config.dynamic;

import lombok.extern.slf4j.Slf4j;

/**
 * 身份证号等证件号字段的存储加解密入口（P0-3 存储加密落地）。
 *
 * <p>与配置密文隔离：使用独立主密钥 {@code xinfei.idcard.crypto-key} 与独立前缀 {@value #PREFIX}，
 * 避免 sys_config 密文与业务证件密文在同一 key 体系下被跨域误读。算法复用
 * {@link ConfigCrypto}（AES-256-GCM，IV 12B + Tag 128b，SHA-256 派生密钥）。</p>
 *
 * <p>兼容策略：</p>
 * <ul>
 *   <li>历史明文（未以 {@code idenc:} 开头）解密时原样返回，保证迁移前后的读取路径都不炸；</li>
 *   <li>写入时一律加密（幂等：已是密文不重复加密），存量明文由一次性迁移脚本收敛；</li>
 *   <li>未配置主密钥时降级为明文透传并打 WARN（不阻断既有部署启动），但会明确提示未加密。</li>
 * </ul>
 */
@Slf4j
public final class IdCardCipher {

    /** 证件号密文前缀，与配置密文 {@code enc:} 区分 */
    public static final String PREFIX = "idenc:";

    private static volatile ConfigCrypto crypto;

    private IdCardCipher() {
    }

    /**
     * 初始化（由各服务启动时装配调用一次）。key 为空则保持未就绪状态。
     */
    public static synchronized void init(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            // 未配置（多数不涉及证件的服务）保持静默，仅在真正加密落库时由 encrypt() 告警
            log.debug("[证件加密] 未配置 xinfei.idcard.crypto-key，证件号将以明文存储");
            crypto = null;
            return;
        }
        crypto = new ConfigCrypto(rawKey, PREFIX);
        log.info("[证件加密] 已启用 AES-256-GCM 存储加密，前缀={}", PREFIX);
    }

    public static boolean isReady() {
        return crypto != null;
    }

    /**
     * 写入前加密：null/空原样返回；已是本域密文不重复加密；未就绪则明文透传并告警。
     */
    public static String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) {
            return plain;
        }
        ConfigCrypto c = crypto;
        if (c == null) {
            log.warn("[证件加密] 主密钥未配置，证件号以明文落库（长度={}）", plain.length());
            return plain;
        }
        if (c.isEncrypted(plain)) {
            return plain;
        }
        return c.encrypt(plain);
    }

    /**
     * 读取时解密：非本域密文（历史明文）原样返回；解密失败（主密钥变更/数据损坏）返回 null 并记 error，
     * 不向上抛异常，避免一条坏数据打挂整个列表接口。
     */
    public static String decrypt(String stored) {
        if (stored == null || stored.isEmpty()) {
            return stored;
        }
        ConfigCrypto c = crypto;
        if (c == null) {
            return stored;
        }
        try {
            return c.decrypt(stored);
        } catch (Exception e) {
            log.error("[证件加密] 解密失败（主密钥是否变更或数据损坏），按不可用处理，密文长度={}", stored.length(), e);
            return null;
        }
    }

    /**
     * 是否为已加密存储值。
     */
    public static boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }
}
