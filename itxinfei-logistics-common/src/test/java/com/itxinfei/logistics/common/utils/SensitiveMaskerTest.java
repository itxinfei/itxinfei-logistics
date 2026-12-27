package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 日志脱敏工具单测：敏感键值对、验证码、手机号、身份证、URL token 段、证件号展示脱敏与识别。
 */
@DisplayName("敏感信息脱敏")
class SensitiveMaskerTest {

    @Test
    @DisplayName("null/空原样返回")
    void testNullEmpty() {
        assertNull(SensitiveMasker.mask(null));
        assertEquals("", SensitiveMasker.mask(""));
        assertNull(SensitiveMasker.maskPhone(null));
        assertEquals("", SensitiveMasker.maskPhone(""));
        assertNull(SensitiveMasker.maskCertNo(null));
        assertEquals("", SensitiveMasker.maskCertNo(""));
    }

    @Test
    @DisplayName("敏感键值对：password/token/pwd 等整体打码，引号形态保留")
    void testKvSensitive() {
        assertEquals("password=***", SensitiveMasker.mask("password=123456"));
        assertEquals("\"password\":\"***\"", SensitiveMasker.mask("\"password\":\"abc123\""));
        assertEquals("token: ***", SensitiveMasker.mask("token: abc.def-123"));
        assertEquals("pwd=***&name=x", SensitiveMasker.mask("pwd=123&name=x"));
        assertEquals("access_key=***", SensitiveMasker.mask("access_key=AKIA1234567890"));
    }

    @Test
    @DisplayName("验证码/code 键值对（4~8 位）打码；非数字码不动")
    void testCodeMask() {
        assertEquals("smsCode=***", SensitiveMasker.mask("smsCode=1234"));
        assertEquals("verify_code=***", SensitiveMasker.mask("verify_code=abcdef"));
        // captcha 由敏感键正则先命中
        assertEquals("captcha=***", SensitiveMasker.mask("captcha=abcd"));
    }

    @Test
    @DisplayName("手机号保留前 3 后 4；非 11 位不动")
    void testMobileMask() {
        assertEquals("手机138****1234号", SensitiveMasker.mask("手机13800001234号"));
        assertEquals("phone=138****1234", SensitiveMasker.mask("phone=13800001234"));
        assertEquals("1380000123", SensitiveMasker.mask("1380000123"));
        assertEquals("138000012345", SensitiveMasker.mask("138000012345"));
    }

    @Test
    @DisplayName("18 位身份证保留前 6 后 4")
    void testIdCardMask() {
        assertEquals("证110101********1234号", SensitiveMasker.mask("证110101199003071234号"));
    }

    @Test
    @DisplayName("URL /online/<token> 末段整段打码")
    void testPathTokenMask() {
        assertEquals("/online/***", SensitiveMasker.mask("/online/abcdefgh1234"));
    }

    @Test
    @DisplayName("maskPhone 只处理手机号本身")
    void testMaskPhoneOnly() {
        assertEquals("138****1234", SensitiveMasker.maskPhone("13800001234"));
        assertEquals("addr Beijing", SensitiveMasker.maskPhone("addr Beijing"));
    }

    @Test
    @DisplayName("maskMobile：<7 位统一 ****，其余前 3 + **** + 后 4（日志严格版，残缺号码不放过）")
    void testMaskMobile() {
        assertEquals("138****1234", SensitiveMasker.maskMobile("13800001234"));
        assertEquals("****", SensitiveMasker.maskMobile("138"));
        assertEquals("****", SensitiveMasker.maskMobile("138000"));
        assertEquals("****", SensitiveMasker.maskMobile(null));
        assertEquals("****", SensitiveMasker.maskMobile(""));
        // 7 位：前 3 + 后 4 已覆盖全字符，不存在明文残留
        assertEquals("138****0123", SensitiveMasker.maskMobile("1380123"));
        // 带分隔符的非标准号码同样不会原样落盘
        assertEquals("138****5678", SensitiveMasker.maskMobile("138-1234-5678"));
    }

    @Test
    @DisplayName("maskName：保留首字其余最多 2 星，与前端 desensitive.ts 口径一致且幂等")
    void testMaskName() {
        assertEquals("张*", SensitiveMasker.maskName("张三"));
        assertEquals("张**", SensitiveMasker.maskName("张三丰"));
        assertEquals("欧**", SensitiveMasker.maskName("欧阳修文"));
        assertEquals("李", SensitiveMasker.maskName("李"));
        assertNull(SensitiveMasker.maskName(null));
        assertEquals("", SensitiveMasker.maskName(""));
        // 幂等：对已脱敏值再调用结果不变，避免前后端双重脱敏出现 张***
        assertEquals("张**", SensitiveMasker.maskName(SensitiveMasker.maskName("张三丰")));
    }

    @Test
    @DisplayName("日志场景：脱敏后文本里搜不到完整手机号与 18 位身份证号（P0-7 验收第 5 条）")
    void testLogTextHasNoPlainSensitive() {
        String logLine = "会员建档 phone=13800001234，证件 110101199003071234，token=abc.def-123，smsCode=8888";
        String masked = SensitiveMasker.mask(logLine);
        assertFalse(masked.contains("13800001234"), "日志不应含完整手机号");
        assertFalse(masked.contains("110101199003071234"), "日志不应含完整身份证号");
        assertFalse(masked.contains("abc.def-123"), "日志不应含明文 token");
        assertFalse(masked.contains("smsCode=8888"), "日志不应含明文验证码");
        assertTrue(masked.contains("138****1234"), "手机号应按前 3 后 4 打码");
        assertTrue(masked.contains("110101********1234"), "身份证应按前 6 后 4 打码");
    }

    @Test
    @DisplayName("maskCertNo：≤4 位全圆点，其余保留后 4 位")
    void testMaskCertNo() {
        assertEquals("••••••••", SensitiveMasker.maskCertNo("1234"));
        assertEquals("••••••••1234", SensitiveMasker.maskCertNo("110101199003071234"));
    }

    @Test
    @DisplayName("isMaskedPhone / isMasked 判定")
    void testMaskedDetection() {
        assertTrue(SensitiveMasker.isMaskedPhone("138****1234"));
        assertFalse(SensitiveMasker.isMaskedPhone("13800001234"));
        assertFalse(SensitiveMasker.isMaskedPhone(null));

        assertTrue(SensitiveMasker.isMasked("••••••••1234"));
        assertFalse(SensitiveMasker.isMasked("110101199003071234"));
        assertFalse(SensitiveMasker.isMasked(null));
    }

    @Test
    @DisplayName("maskAddress：隐藏到单元户室号（PI-01 面单渲染脱敏）")
    void testMaskAddress() {
        // 规格示例：XX路1号3单元502室 → XX路1号3单元***
        assertEquals("XX路1号3单元***", SensitiveMasker.maskAddress("XX路1号3单元502室"));
        assertEquals("XX路1号3单元***", SensitiveMasker.maskAddress("XX路1号3单元502"));
        assertEquals("XX大道88号5楼***", SensitiveMasker.maskAddress("XX大道88号5楼502室"));
        assertEquals("XX路1号***", SensitiveMasker.maskAddress("XX路1号302室"));
        // 「502 室」这类数字与室之间有空格的真实写法（面单地址常见）
        assertEquals("XX大道88号5楼***", SensitiveMasker.maskAddress("XX大道88号5楼 502 室"));
        // 真实写法：数字与「室」之间有空格、门牌各段之间也有空格
        String spaced = SensitiveMasker.maskAddress("浙江省杭州市西湖区文三路 100 号 3 幢 502 室");
        assertFalse(spaced.contains("502"), "空格写法的户室号同样要隐掉");
        // 无户室标识的地址不误伤门牌号
        assertEquals("XX路1号", SensitiveMasker.maskAddress("XX路1号"));
        assertNull(SensitiveMasker.maskAddress(null));
        assertEquals("", SensitiveMasker.maskAddress(""));
        // 不含明文户室号：结果里搜不到 502
        assertFalse(SensitiveMasker.maskAddress("XX路1号3单元502室").contains("502"));
    }
}
