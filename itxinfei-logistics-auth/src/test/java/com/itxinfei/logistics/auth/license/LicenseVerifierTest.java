package com.itxinfei.logistics.auth.license;

import com.itxinfei.logistics.auth.common.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LicenseVerifier 单测：自造 RSA 密钥对完成真实 SHA256withRSA 验签，
 * 覆盖来源判定、读取优先级、原子落盘/删除，以及全部拒绝分支。
 */
@DisplayName("授权码验签器")
class LicenseVerifierTest {

    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    @TempDir
    Path tempDir;

    private LicenseVerifier verifier;
    private KeyPair keyPair;
    private KeyPair otherPair;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keyPair = gen.generateKeyPair();
        otherPair = gen.generateKeyPair();
        verifier = new LicenseVerifier(tempDir.toString());
        // 构造器加载的是 classpath 固定公钥，这里换成测试自建密钥对以便自签自验
        ReflectionTestUtils.setField(verifier, "publicKey", keyPair.getPublic());
    }

    /** 用指定私钥签发授权码：base64url(payload) + "." + base64url(sig over payloadB64 ASCII)。 */
    private String sign(String payloadJson, PrivateKey privateKey) throws Exception {
        String payloadB64 = URL_ENCODER.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(privateKey);
        s.update(payloadB64.getBytes(StandardCharsets.US_ASCII));
        return payloadB64 + "." + URL_ENCODER.encodeToString(s.sign());
    }

    private String signRawPayload(String payloadB64, PrivateKey privateKey) throws Exception {
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(privateKey);
        s.update(payloadB64.getBytes(StandardCharsets.US_ASCII));
        return payloadB64 + "." + URL_ENCODER.encodeToString(s.sign());
    }

    // ---------- 正常解析 ----------

    @Test
    @DisplayName("签名正确时完整解析载荷字段")
    void testVerifyParsesFullPayload() throws Exception {
        String raw = sign("{\"licensee\":\"心飞\",\"type\":\"ENTERPRISE\",\"instances\":3,"
                + "\"machineId\":\"M-1\",\"issuedAt\":1700000000000,\"expiresAt\":1800000000000,"
                + "\"aud\":\"xinfei-tms\"}", keyPair.getPrivate());

        DecodedLicense d = verifier.verify(raw);

        assertEquals("心飞", d.getLicensee());
        assertEquals("ENTERPRISE", d.getType());
        assertEquals(3, d.getInstances());
        assertEquals("M-1", d.getMachineId());
        assertEquals(1700000000000L, d.getIssuedAt());
        assertEquals(1800000000000L, d.getExpiresAt());
        assertEquals("xinfei-tms", d.getAud());
    }

    @Test
    @DisplayName("instances 缺省为 1；expiresAt 为 0 或缺失均视为永久")
    void testDefaultsForMissingFields() throws Exception {
        DecodedLicense d1 = verifier.verify(sign("{\"type\":\"PERSONAL\"}", keyPair.getPrivate()));
        assertEquals(1, d1.getInstances());
        assertNull(d1.getExpiresAt());
        assertNull(d1.getIssuedAt());
        assertNull(d1.getMachineId());
        assertNull(d1.getAud());

        DecodedLicense d2 = verifier.verify(sign(
                "{\"type\":\"PERSONAL\",\"expiresAt\":0}", keyPair.getPrivate()));
        assertNull(d2.getExpiresAt(), "expiresAt=0 应归一为永久(null)");
    }

    @Test
    @DisplayName("授权码首尾空白被 trim 后再验签")
    void testVerifyTrimsInput() throws Exception {
        String raw = sign("{\"type\":\"PERSONAL\"}", keyPair.getPrivate());
        DecodedLicense d = verifier.verify("  " + raw + "  ");
        assertEquals("PERSONAL", d.getType());
    }

    // ---------- 来源判定 / 读写 ----------

    @Test
    @DisplayName("无授权文件且环境变量未设时来源为 NONE，读取为空")
    void testNoneSourceWhenNoFile() {
        assertEquals(LicenseVerifier.KeySource.NONE, verifier.currentSource());
        assertFalse(verifier.isEnvManaged());
        assertTrue(verifier.readRawKey().isEmpty());
    }

    @Test
    @DisplayName("落盘 license.key 后来源为 FILE，读取做 trim")
    void testFileSourceReadsTrimmed() throws Exception {
        Files.writeString(tempDir.resolve(LicenseVerifier.KEY_FILE_NAME), "  raw-key-value \n",
                StandardCharsets.UTF_8);

        assertEquals(LicenseVerifier.KeySource.FILE, verifier.currentSource());
        assertFalse(verifier.isEnvManaged());
        assertEquals("raw-key-value", verifier.readRawKey().orElseThrow());
    }

    @Test
    @DisplayName("saveKey 原子写入并归一为首尾无空白单行")
    void testSaveKeyWritesCleanLine() throws Exception {
        verifier.saveKey("  some-license-key  ");

        Path keyFile = tempDir.resolve(LicenseVerifier.KEY_FILE_NAME);
        assertTrue(Files.isRegularFile(keyFile));
        assertEquals("some-license-key", Files.readString(keyFile).trim());
    }

    @Test
    @DisplayName("saveKey 覆盖旧值；deleteKey 存在返回 true、不存在返回 false")
    void testOverwriteAndDelete() throws Exception {
        verifier.saveKey("first");
        verifier.saveKey("second");
        assertEquals("second", Files.readString(tempDir.resolve(LicenseVerifier.KEY_FILE_NAME)).trim());

        assertTrue(verifier.deleteKey());
        assertFalse(verifier.deleteKey(), "重复删除应返回 false 而非抛错");
    }

    // ---------- 拒绝分支 ----------

    @Test
    @DisplayName("结构非法一律报「应为 载荷.签名 两段」")
    void testMalformedStructure() {
        for (String raw : new String[]{null, "", "abc", "a.b.c", ".abc", "abc.", "abc.."}) {
            BizException ex = assertThrows(BizException.class, () -> verifier.verify(raw));
            assertEquals("授权码格式不正确，应为 载荷.签名 两段", ex.getMessage(), "raw=" + raw);
        }
    }

    @Test
    @DisplayName("Base64 无法解码时报解码失败")
    void testBadBase64() {
        BizException ex = assertThrows(BizException.class, () -> verifier.verify("a!!!.b???"));
        assertEquals("授权码格式不正确（Base64 解码失败）", ex.getMessage());
    }

    @Test
    @DisplayName("签名不符（换一把公钥）报签名校验失败")
    void testSignatureMismatch() throws Exception {
        String raw = sign("{\"type\":\"PERSONAL\"}", keyPair.getPrivate());
        ReflectionTestUtils.setField(verifier, "publicKey", otherPair.getPublic());

        BizException ex = assertThrows(BizException.class, () -> verifier.verify(raw));
        assertEquals("授权码签名校验失败（可能已损坏或非本系统签发）", ex.getMessage());
    }

    @Test
    @DisplayName("公钥未就绪时报联系管理员，不做后续解析")
    void testPublicKeyMissing() {
        ReflectionTestUtils.setField(verifier, "publicKey", null);

        BizException ex = assertThrows(BizException.class, () -> verifier.verify("anything.anything"));
        assertEquals("授权验签公钥未就绪，请联系管理员", ex.getMessage());
    }

    @Test
    @DisplayName("签名正确但载荷不是 JSON 报载荷解析失败")
    void testPayloadNotJson() throws Exception {
        String notJsonB64 = URL_ENCODER.encodeToString("not a json".getBytes(StandardCharsets.UTF_8));
        String raw = signRawPayload(notJsonB64, keyPair.getPrivate());

        BizException ex = assertThrows(BizException.class, () -> verifier.verify(raw));
        assertEquals("授权码载荷解析失败", ex.getMessage());
    }

    @Test
    @DisplayName("载荷缺少 type 字段单独报错")
    void testPayloadMissingType() throws Exception {
        String raw = sign("{\"licensee\":\"心飞\"}", keyPair.getPrivate());

        BizException ex = assertThrows(BizException.class, () -> verifier.verify(raw));
        assertEquals("授权码缺少 type 字段", ex.getMessage());
    }

    @Test
    @DisplayName("载荷中空白字符串字段归一为 null")
    void testBlankFieldsBecomeNull() throws Exception {
        String raw = sign("{\"licensee\":\"  \",\"type\":\"PERSONAL\",\"machineId\":\" \","
                + "\"aud\":\"\"}", keyPair.getPrivate());

        DecodedLicense d = verifier.verify(raw);
        assertNull(d.getLicensee());
        assertNull(d.getMachineId());
        assertNull(d.getAud());
    }

}
