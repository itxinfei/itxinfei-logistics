package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RuntimeUtils 单测：进程名/PID 解析自洽，线程 ID 为正。
 */
@DisplayName("运行时工具")
class RuntimeUtilsTest {

    @Test
    @DisplayName("runtimeName 形如 pid@host，getPid 解析一致且 > 0")
    void testPidParsing() {
        String name = RuntimeUtils.getRuntimeName();
        assertTrue(name != null && !name.isEmpty(), "runtimeName 不应为空");
        assertTrue(name.contains("@"), "runtimeName 应含 @: " + name);
        long expected = Long.parseLong(name.split("@")[0]);
        assertEquals(expected, RuntimeUtils.getPid().longValue());
        assertTrue(RuntimeUtils.getPid() > 0);
    }

    @Test
    @DisplayName("当前线程 ID 为正")
    void testCurrentThreadId() {
        assertTrue(RuntimeUtils.getCurrentThreadId() > 0);
    }
}
