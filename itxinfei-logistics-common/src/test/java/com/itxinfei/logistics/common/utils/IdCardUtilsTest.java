package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 身份证校验工具单测（CMP-03④）。
 *
 * <p>锁死校验口径：长度、数字、生日合法性与年龄范围、地区码、18 位校验位。
 * 合法样本 {@code 110101199003072340} 的校验位由标准 GB 11643 权重表人工推算为 0，
 * 不是用被测代码反推的，避免“实现错了测试也跟着错”。</p>
 */
class IdCardUtilsTest {

    /** 前 17 位 11010119900307234，按 GB 11643 加权求和 188 % 11 = 1 → 校验码 "0" */
    private static final String VALID_18 = "110101199003072340";

    @Test
    void 合法18位_返回null() {
        assertNull(IdCardUtils.IdentityCardVerification(VALID_18));
    }

    @Test
    void 合法15位老号_补19后校验通过_返回null() {
        assertNull(IdCardUtils.IdentityCardVerification("110101900307234"));
    }

    @Test
    void 长度既非15也非18_报长度错误() {
        assertEqualsByMessage("12345", "身份证号码长度应该为15位或18位");
        assertEqualsByMessage("", "身份证号码长度应该为15位或18位");
        assertEqualsByMessage("11010119900307234", "身份证号码长度应该为15位或18位");
    }

    @Test
    void 前17位含非数字_报数字错误() {
        assertEqualsByMessage("1101011990030723A0",
                "身份证15位号码都应为数字;18位号码除最后一位外,都应为数字");
    }

    @Test
    void 末位非0到X字符_按校验失败报无效() {
        assertEqualsByMessage("11010119900307234A", "身份证无效，不是合法的身份证号码");
    }

    @Test
    void 校验位错误_报无效() {
        assertEqualsByMessage("110101199003072341", "身份证无效，不是合法的身份证号码");
    }

    @Test
    void 出生日期格式非法_报生日无效() {
        assertEqualsByMessage("110101199013072340", "身份证生日无效");
    }

    @Test
    void 出生日期在未来_报生日不在有效范围() {
        assertEqualsByMessage("110101299003072340", "身份证生日不在有效范围");
    }

    @Test
    void 出生年份超过150岁_报生日不在有效范围() {
        assertEqualsByMessage("110101180003072340", "身份证生日不在有效范围");
    }

    @Test
    void 地区码不在编码表_报地区编码错误() {
        assertEqualsByMessage("990101199003072340", "身份证地区编码错误");
    }

    @Test
    void null输入_捕获异常后返回null而非抛出() {
        assertNull(IdCardUtils.IdentityCardVerification(null));
    }

    @Test
    void isStrDate_合法与非法日期() {
        assertTrue(IdCardUtils.isStrDate("1990-03-07"));
        assertFalse(IdCardUtils.isStrDate("1990-13-07"));
    }

    private static void assertEqualsByMessage(String idCard, String expected) {
        String msg = IdCardUtils.IdentityCardVerification(idCard);
        assertTrue(expected.equals(msg), "期望[" + expected + "]实际[" + msg + "] id=" + idCard);
    }
}
