package com.itxinfei.logistics.common.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日志敏感信息脱敏工具（T-SEC-01/E2：日志中禁止出现明文密码/验证码/token/手机号/身份证）
 *
 * <p>供网关请求日志与各业务服务日志统一复用：对待记录的文本先经 {@link #mask(String)}
 * 再输出。覆盖口径（《69》E2）：password / captcha / code / token 键值对、
 * 11 位手机号（1[3-9] 开头）、18 位身份证号。</p>
 *
 * <p>另提供 {@link #maskCertNo(String)}：证件号/单号展示脱敏（CMP-01③/CMP-03④）。</p>
 *
 * <p>非 Spring 组件，纯静态工具，无状态。</p>
 */
public final class SensitiveMasker {

    /** password/token/secret 类键值对（query 串 / JSON / yml 风格），值整体替换为 *** */
    private static final Pattern KV_SENSITIVE = Pattern.compile(
            "(?i)(\"?(?:password|passwd|pwd|token|captcha|secret|access_?key|api_?key)\"?\\s*[=:]\\s*)(\"?)([^\"&\\s,}]+)\\2");

    /** 验证码/code 键值对（泛化键名较易误伤，仅匹配常见写法） */
    private static final Pattern KV_CODE = Pattern.compile(
            "(?i)(\"?(?:captcha|verify_?code|sms_?code|code)\"?\\s*[=:]\\s*)(\"?)([A-Za-z0-9]{4,8})\\2");

    /** 11 位手机号（1[3-9] 开头），保留前 3 后 4 */
    private static final Pattern MOBILE = Pattern.compile("(?<![0-9])(1[3-9]\\d)\\d{4}(\\d{4})(?![0-9])");

    /** 18 位身份证号（含末位 X），保留前 6 后 4 */
    private static final Pattern ID_CARD = Pattern.compile(
            "(?<![0-9Xx])(\\d{6})\\d{8}(\\d{3}[0-9Xx])(?![0-9Xx])");

    /** URL 路径中的敏感动作末段（如 /online/<token> 强制下线），整段打码 */
    private static final Pattern PATH_TOKEN = Pattern.compile(
            "(?i)(/online/)([A-Za-z0-9_\\-\\.]{8,})");

    /** 证件号脱敏圆点占位符（与 ConfigCrypto.mask 同形，避免同类信息出现两种视觉口径） */
    private static final String DOT = "•";

    /** 地址户室号段：末尾的「数字 + 室/房/户」，如 XX路1号3单元502室 → 命中 502室；容忍「502 室」这类空格写法 */
    private static final Pattern ADDRESS_ROOM = Pattern.compile("(\\d+)\\s*(?:室|房|户)$");

    /** 单元后的户室号（无室/房/户字尾），如 XX路1号3单元502 → 命中 502 */
    private static final Pattern ADDRESS_UNIT_ROOM = Pattern.compile("(?<=单元)(\\d+)\\s*$");

    private SensitiveMasker() {
    }

    /**
     * 对文本做统一脱敏：键值对敏感键 → ***；手机号 → 138****1234；身份证 → 110101********1234。
     *
     * @param text 原始文本（如 query 串、请求头值、URI 路径），null 原样返回
     * @return 脱敏后的文本
     */
    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = KV_SENSITIVE.matcher(text).replaceAll("$1$2***$2");
        out = KV_CODE.matcher(out).replaceAll("$1$2***$2");
        out = MOBILE.matcher(out).replaceAll("$1****$2");
        out = ID_CARD.matcher(out).replaceAll("$1********$2");
        out = PATH_TOKEN.matcher(out).replaceAll("$1***");
        return out;
    }

    /**
     * 手机号展示脱敏：保留前 3 后 4，中间四位打码（如 138****1234）。
     *
     * <p>R6-4：面单手机号/地址、司机与会员手机号等个人信息的查询展示须脱敏；
     * 与 {@link #mask(String)} 的区别是只处理手机号本身，不误伤文本中的其它内容。</p>
     *
     * @param value 原值；null / 空串原样返回
     * @return 脱敏后的值
     */
    public static String maskPhone(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return MOBILE.matcher(value).replaceAll("$1****$2");
    }

    /**
     * 手机号脱敏（严格版）：不校验是否为标准 11 位号码，长度不足 7 位整体打码为 ****，
     * 其余保留前 3 后 4。用于日志记录，避免残缺/异常号码绕过脱敏原样落盘。
     *
     * @param value 原值；null / 空串返回 ****
     * @return 脱敏后的值
     */
    public static String maskMobile(String value) {
        if (value == null || value.isEmpty() || value.length() < 7) {
            return "****";
        }
        return value.substring(0, 3) + "****" + value.substring(value.length() - 4);
    }

    /**
     * 姓名展示脱敏：保留首字，其余最多 2 星（PI-02）。1 字原样；2 字「张*」；3 字及以上「张**」。
     *
     * <p>与前端 courier/common/utils/desensitive.ts:maskName 及管理端 sensitive.ts
     * 2026-12-19 拍板口径一致；本方法幂等，对已脱敏值再调用结果不变。</p>
     *
     * @param value 原值；null / 空串原样返回
     * @return 脱敏后的姓名
     */
    public static String maskName(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        if (value.length() == 1) {
            return value;
        }
        int stars = Math.min(value.length() - 1, 2);
        // 注意：必须 append(char)，不能写 new StringBuilder(char)——那样会命中 StringBuilder(int capacity) 重载
        StringBuilder out = new StringBuilder(4).append(value.charAt(0));
        for (int i = 0; i < stars; i++) {
            out.append('*');
        }
        return out.toString();
    }

    /**
     * 证件号/单号展示脱敏：长度 ≤4 全部遮掩；其余保留后 4 位，前面统一圆点
     * （对齐 sys_config ConfigCrypto.mask 口径）。CMP-01③/CMP-03④：证件号属敏感信息，展示须脱敏。
     *
     * @param value 原值；null 保持 null（不转空串，避免保存链路把它当“已清空”）
     * @return 脱敏后的值
     */
    public static String maskCertNo(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        if (value.length() <= 4) {
            return DOT.repeat(8);
        }
        return DOT.repeat(8) + value.substring(value.length() - 4);
    }

    /**
     * 是否为手机号脱敏形态（含 ****）。用于保存入参识别：用户未查看明文直接提交时，
     * 服务端据此跳过该字段更新，避免把打码串写回库。
     */
    public static boolean isMaskedPhone(String value) {
        return value != null && value.contains("****");
    }

    /**
     * 是否为脱敏形态（含圆点占位符）。用于保存入参识别：用户未查看明文直接提交时，
     * 服务端据此跳过该字段更新，避免把打码串写回库。
     */
    public static boolean isMasked(String value) {
        return value != null && value.contains(DOT);
    }

    /**
     * 地址展示脱敏（PI-01 / 《104》§3.2）：隐藏到「单元户室号」，如
     * {@code XX路1号3单元502室} → {@code XX路1号3单元***}。
     *
     * <p>只处理末尾户室段：{@code 数字+室/房/户}，或「单元」后的纯数字。没有户室标识的地址
     * （如仅到 {@code XX路1号}）原样返回——宁可漏脱敏也不误伤门牌号本身之外的信息；
     * 库内始终存明文，本方法只在渲染层使用（面单 HTML/PDF），禁止把结果写回地址字段。</p>
     *
     * @param value 原值；null / 空串原样返回
     * @return 脱敏后的地址
     */
    public static String maskAddress(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        Matcher m = ADDRESS_ROOM.matcher(value);
        if (m.find()) {
            return trimTrailingBlank(value.substring(0, m.start())) + "***";
        }
        Matcher unit = ADDRESS_UNIT_ROOM.matcher(value);
        if (unit.find()) {
            return trimTrailingBlank(value.substring(0, unit.start())) + "***";
        }
        return value;
    }

    /** 去掉尾部空白（户室号前常有空格，如「3 幢 502 室」，避免脱敏后留一个悬空空格） */
    private static String trimTrailingBlank(String value) {
        int end = value.length();
        while (end > 0 && Character.isWhitespace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }
}
