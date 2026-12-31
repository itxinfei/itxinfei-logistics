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
        // R-common-015：空串改由前置校验给出"不能为空"，不再落到长度校验
        assertEqualsByMessage("", "身份证号不能为空");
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

    /**
     * 前 17 位 {@code 11010519491231002}，按 GB 11643 加权求和 167 % 11 = 2 → 校验码为 X。
     *
     * <p>回归用：旧实现用 {@code equals} 比对，而权重表算出的是小写 {@code x}，
     * 实体证件与用户手输几乎都是大写 {@code X}，导致合法持证人被报"身份证无效"（PI-04 实名收寄卡死）。</p>
     */
    @Test
    void 校验位为大写X的合法号_返回null() {
        assertNull(IdCardUtils.IdentityCardVerification("11010519491231002X"));
    }

    @Test
    void 校验位为小写x的合法号_同样通过() {
        assertNull(IdCardUtils.IdentityCardVerification("11010519491231002x"));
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
    void null或空白输入_明确拒绝而非当成校验通过() {
        // R-common-015（2026-12-25 拍板）：入参为空必须给出错误文案，
        // 旧实现会落到 catch 返回 null，被调用方 isNotBlank 判成"通过"。
        assertEqualsByMessage(null, "身份证号不能为空");
        assertEqualsByMessage("   ", "身份证号不能为空");
    }

    @Test
    void 畸形输入_一律给出错误文案而非返回null() {
        // 锁定新口径：任何未明确通过的输入都不得返回 null
        // （调用方 CourierController 用 isNotBlank 判"非空即失败"，null 等于被放过）。
        String allNine = "999999999999999999";
        String msg = IdCardUtils.IdentityCardVerification(allNine);
        assertTrue(msg != null && !msg.isEmpty(), "畸形输入不得返回 null（会被当成通过）: " + msg);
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
