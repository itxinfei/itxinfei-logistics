package com.itxinfei.logistics.gateway.filter;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IpMatcher 单测：精确地址、CIDR、脏条目容忍、空值口径。
 */
class IpMatcherTest {

    @Test
    void exactMatch() {
        IpMatcher matcher = IpMatcher.parse(List.of("1.2.3.4", "2001:db8::1"));
        assertTrue(matcher.matches("1.2.3.4"));
        assertTrue(matcher.matches("2001:db8::1"));
        assertFalse(matcher.matches("1.2.3.5"));
        assertFalse(matcher.matches("2001:db8::2"));
    }

    @Test
    void cidrMatch() {
        IpMatcher matcher = IpMatcher.parse(List.of("192.168.20.0/24", "10.0.0.0/8"));
        assertTrue(matcher.matches("192.168.20.1"));
        assertTrue(matcher.matches("192.168.20.255"));
        assertFalse(matcher.matches("192.168.21.1"));
        assertTrue(matcher.matches("10.1.2.3"));
        assertFalse(matcher.matches("11.1.2.3"));
    }

    @Test
    void slash32AndSlash0() {
        IpMatcher exact = IpMatcher.parse(List.of("8.8.8.8/32"));
        assertTrue(exact.matches("8.8.8.8"));
        assertFalse(exact.matches("8.8.8.9"));

        IpMatcher all = IpMatcher.parse(List.of("0.0.0.0/0"));
        assertTrue(all.matches("203.0.113.7"));
        assertFalse(all.matches("not-an-ip"));
    }

    @Test
    void dirtyEntriesAreIgnored() {
        // 非法 CIDR（前缀越界/非数字）整条丢弃，不得误伤其它地址
        IpMatcher matcher = IpMatcher.parse(List.of("1.2.3.4/33", "10.0.0.0/abc", "", "  "));
        assertFalse(matcher.matches("1.2.3.4"));
        assertFalse(matcher.matches("10.0.0.1"));
    }

    @Test
    void commaSeparatedMembersAreFlattened() {
        // Redis SET 的一个成员里塞了多个条目的情况
        IpMatcher matcher = IpMatcher.parse(List.of("1.2.3.4, 5.6.7.0/24"));
        assertTrue(matcher.matches("1.2.3.4"));
        assertTrue(matcher.matches("5.6.7.99"));
        assertFalse(matcher.matches("5.6.8.1"));
    }

    @Test
    void nullAndBlankNeverMatch() {
        IpMatcher matcher = IpMatcher.parse("1.2.3.4");
        assertFalse(matcher.matches(null));
        assertFalse(matcher.matches(""));
        assertFalse(matcher.matches("   "));
    }
}
