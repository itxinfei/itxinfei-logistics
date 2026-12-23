package com.itxinfei.logistics.gateway.filter;

import java.util.ArrayList;
import java.util.List;

/**
 * IP 黑名单匹配器（网关 IpBlacklistFilter 使用）。
 *
 * <p>支持两类写法：</p>
 * <ul>
 *   <li>精确地址：{@code 1.2.3.4}（IPv4）、{@code 2001:db8::1}（IPv6 仅精确文本匹配）；</li>
 *   <li>CIDR 网段：{@code 10.0.0.0/8}、{@code 192.168.20.0/24}（仅 IPv4）。</li>
 * </ul>
 *
 * <p>纯字符串/整数运算，不引第三方依赖。解析失败的条目直接忽略并告警，不抛异常——
 * 黑名单是防御项，不能因为一条脏配置让网关启动失败或请求报错。</p>
 */
public final class IpMatcher {

    /** CIDR 归一化结果：[网络地址, 掩码]，两者均为无符号 32 位 int 的 long 表示 */
    private final List<long[]> cidrs = new ArrayList<>();
    private final List<String> exact = new ArrayList<>();

    private IpMatcher() {
    }

    /**
     * 从一组名单条目构建匹配器。条目可以是单个 IP/CIDR，也可以是用逗号/空白分隔的串
     * （Redis SET 的一个成员里塞多个条目的情况）。空/null 返回永假匹配器。
     */
    public static IpMatcher parse(List<String> entries) {
        IpMatcher matcher = new IpMatcher();
        if (entries == null) {
            return matcher;
        }
        for (String raw : entries) {
            if (raw == null) {
                continue;
            }
            for (String item : raw.split("[,\\s]+")) {
                matcher.add(item.trim());
            }
        }
        return matcher;
    }

    public static IpMatcher parse(String csv) {
        List<String> list = new ArrayList<>();
        if (csv != null && !csv.isBlank()) {
            for (String item : csv.split("[,\\s]+")) {
                list.add(item.trim());
            }
        }
        return parse(list);
    }

    private void add(String entry) {
        if (entry.isEmpty()) {
            return;
        }
        int slash = entry.indexOf('/');
        if (slash >= 0) {
            String addr = entry.substring(0, slash);
            String prefix = entry.substring(slash + 1);
            Long network = ipv4ToLong(addr);
            Integer bits = parsePrefix(prefix);
            if (network == null || bits == null) {
                return;
            }
            long mask = bits == 0 ? 0L : (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL;
            cidrs.add(new long[]{network & mask, mask});
        } else {
            exact.add(entry.toLowerCase());
        }
    }

    /** ip 是否命中名单；空/null 一律不命中 */
    public boolean matches(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        String normalized = ip.trim().toLowerCase();
        if (exact.contains(normalized)) {
            return true;
        }
        Long value = ipv4ToLong(normalized);
        if (value == null) {
            return false;
        }
        for (long[] cidr : cidrs) {
            if ((value & cidr[1]) == cidr[0]) {
                return true;
            }
        }
        return false;
    }

    private static Integer parsePrefix(String text) {
        try {
            int bits = Integer.parseInt(text.trim());
            return (bits >= 0 && bits <= 32) ? bits : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** IPv4 点分十进制转无符号 long；非法返回 null（IPv6 不支持 CIDR 数值化，返回 null） */
    private static Long ipv4ToLong(String ip) {
        String[] parts = ip.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        long value = 0L;
        for (String part : parts) {
            try {
                int octet = Integer.parseInt(part);
                if (octet < 0 || octet > 255) {
                    return null;
                }
                value = (value << 8) | octet;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return value & 0xFFFFFFFFL;
    }
}
