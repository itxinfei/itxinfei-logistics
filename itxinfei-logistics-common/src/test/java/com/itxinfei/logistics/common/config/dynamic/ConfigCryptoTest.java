package com.itxinfei.logistics.common.config.dynamic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 参数配置敏感值加解密单测：AES-256-GCM 往返、随机 IV、enc: 前缀识别、历史明文兼容、防篡改。
 */
@DisplayName("敏感配置加解密")
class ConfigCryptoTest {

    private final ConfigCrypto crypto = new ConfigCrypto("unit-test-master-key");

    @Test
    @DisplayName("rawKey 为空/空白 → IllegalArgumentException")
    void testBlankKeyRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ConfigCrypto(null));
        assertThrows(IllegalArgumentException.class, () -> new ConfigCrypto("   "));
    }

    @Test
    @DisplayName("null/空串加密原样返回，不做加密")
    void testEmptyEncryptPassthrough() {
        assertNull(crypto.encrypt(null));
        assertEquals("", crypto.encrypt(""));
    }

    @Test
    @DisplayName("加密→解密往返还原；密文带 enc: 前缀；同明文两次密文不同（随机 IV）")
    void testRoundTripAndRandomIv() {
        String plain = "百度地图AK-secret-中文";
        String c1 = crypto.encrypt(plain);
        String c2 = crypto.encrypt(plain);
        assertTrue(c1.startsWith("enc:"));
        assertTrue(c2.startsWith("enc:"));
        assertNotEquals(c1, c2, "相同明文两次密文应不同（IV 随机）");
        assertEquals(plain, crypto.decrypt(c1));
        assertEquals(plain, crypto.decrypt(c2));
    }

    @Test
    @DisplayName("无 enc: 前缀的历史明文 decrypt 原样返回")
    void testPlaintextCompatible() {
        assertEquals("legacy-plain-value", crypto.decrypt("legacy-plain-value"));
        assertNull(crypto.decrypt(null));
        assertEquals("", crypto.decrypt(""));
    }

    @Test
    @DisplayName("篡改密文 → 解密抛 IllegalStateException（GCM 完整性校验）")
    void testTamperDetected() {
        String cipher = crypto.encrypt("secret");
        String tampered = cipher.substring(0, cipher.length() - 2) + "XX";
        assertThrows(IllegalStateException.class, () -> crypto.decrypt(tampered));
    }

    @Test
    @DisplayName("isEncrypted 仅认 enc: 前缀")
    void testIsEncrypted() {
        assertTrue(crypto.isEncrypted(crypto.encrypt("x")));
        assertFalse(crypto.isEncrypted("plain"));
        assertFalse(crypto.isEncrypted(null));
    }

    @Test
    @DisplayName("mask：空值返回空串；≤4 全遮；长值保留后 4 位")
    void testMask() {
        assertEquals("", ConfigCrypto.mask(null));
        assertEquals("", ConfigCrypto.mask(""));
        assertEquals("••••••••", ConfigCrypto.mask("1234"));
        assertEquals("••••••••5678", ConfigCrypto.mask("ABCD5678"));
    }
}
