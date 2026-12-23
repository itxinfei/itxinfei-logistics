package com.itxinfei.logistics.common.config.dynamic;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 证件号存储加密（P0-3）单元测试：前缀隔离、往返一致、历史明文兼容、幂等、未配置降级。
 */
class IdCardCipherTest {

    private static final String KEY = "unit-test-idcard-key-20261223";
    private static final String ID_CARD = "110101199003078888";

    @BeforeEach
    void setUp() {
        IdCardCipher.init(KEY);
    }

    @AfterEach
    void tearDown() {
        // 空 key 重置为未就绪，避免污染其他用例
        IdCardCipher.init("");
    }

    @Test
    @DisplayName("加密结果以 idenc: 前缀标识，且与明文不同")
    void encryptProducesPrefixedCipherText() {
        String cipher = IdCardCipher.encrypt(ID_CARD);

        assertTrue(cipher.startsWith(IdCardCipher.PREFIX), "密文必须带 idenc: 前缀");
        assertNotEquals(ID_CARD, cipher, "密文不能等于明文");
        assertTrue(IdCardCipher.isEncrypted(cipher));
    }

    @Test
    @DisplayName("密文可解密还原为原始证件号")
    void decryptRestoresPlainText() {
        String cipher = IdCardCipher.encrypt(ID_CARD);

        assertEquals(ID_CARD, IdCardCipher.decrypt(cipher));
    }

    @Test
    @DisplayName("每次加密 IV 随机，同一明文两次密文不同")
    void encryptUsesRandomIv() {
        String c1 = IdCardCipher.encrypt(ID_CARD);
        String c2 = IdCardCipher.encrypt(ID_CARD);

        assertNotEquals(c1, c2, "随机 IV 应导致密文不重复");
        assertEquals(ID_CARD, IdCardCipher.decrypt(c1));
        assertEquals(ID_CARD, IdCardCipher.decrypt(c2));
    }

    @Test
    @DisplayName("历史明文（非 idenc: 前缀）解密时原样返回")
    void decryptPassesThroughLegacyPlainText() {
        assertEquals(ID_CARD, IdCardCipher.decrypt(ID_CARD));
        assertFalse(IdCardCipher.isEncrypted(ID_CARD));
    }

    @Test
    @DisplayName("已是本域密文时不重复加密（幂等）")
    void encryptIsIdempotentForCipherText() {
        String cipher = IdCardCipher.encrypt(ID_CARD);

        assertSame(cipher, IdCardCipher.encrypt(cipher), "已加密值不应被二次加密");
        assertEquals(ID_CARD, IdCardCipher.decrypt(IdCardCipher.encrypt(cipher)));
    }

    @Test
    @DisplayName("null / 空串原样返回")
    void nullAndEmptyPassThrough() {
        assertEquals(null, IdCardCipher.encrypt(null));
        assertEquals("", IdCardCipher.encrypt(""));
        assertEquals(null, IdCardCipher.decrypt(null));
        assertEquals("", IdCardCipher.decrypt(""));
    }

    @Test
    @DisplayName("未配置主密钥时降级明文透传，不抛异常")
    void fallsBackToPlainTextWhenKeyMissing() {
        IdCardCipher.init("");

        assertFalse(IdCardCipher.isReady());
        assertEquals(ID_CARD, IdCardCipher.encrypt(ID_CARD), "未就绪时应明文透传");
        assertEquals(ID_CARD, IdCardCipher.decrypt(ID_CARD));
    }

    @Test
    @DisplayName("换主密钥后旧密文解密降级为 null，不抛异常打挂列表接口")
    void decryptDegradesToNullOnWrongKey() {
        String cipher = IdCardCipher.encrypt(ID_CARD);

        IdCardCipher.init("another-different-key-20261223");
        assertNull(IdCardCipher.decrypt(cipher), "换钥后应降级为 null 而不是抛异常");
    }
}
