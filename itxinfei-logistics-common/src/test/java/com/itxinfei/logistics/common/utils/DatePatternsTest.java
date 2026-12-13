package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 日期格式常量单测：三个格式串与 Jackson/服务配置约定一致。
 */
@DisplayName("日期格式常量")
class DatePatternsTest {

    @Test
    @DisplayName("DATE / DATE_TIME / TIME 常量值")
    void testPatternValues() {
        assertEquals("yyyy-MM-dd", DatePatterns.DATE);
        assertEquals("yyyy-MM-dd HH:mm:ss", DatePatterns.DATE_TIME);
        assertEquals("HH:mm:ss", DatePatterns.TIME);
    }
}
