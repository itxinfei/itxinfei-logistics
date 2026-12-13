package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Snowflake IdWorker 单测：构造参数边界、位结构还原、序列唯一与单调、datacenter 系统属性解析。
 */
@DisplayName("Snowflake IdWorker")
class IdWorkerTest {

    private static final long MAX_WORKER_ID = 31L;
    private static final long MAX_DATACENTER_ID = 31L;
    private static final String PROP = "snowflake.datacenter.id";

    @AfterEach
    void clearProperty() {
        System.clearProperty(PROP);
    }

    @Test
    @DisplayName("构造越界：workerId/datacenterId 超 [0,31] 抛 IllegalArgumentException")
    void testConstructorBounds() {
        assertThrows(IllegalArgumentException.class, () -> new IdWorker(MAX_WORKER_ID + 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new IdWorker(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new IdWorker(0, MAX_DATACENTER_ID + 1));
        assertThrows(IllegalArgumentException.class, () -> new IdWorker(0, -1));
        // 边界值本身合法
        new IdWorker(MAX_WORKER_ID, MAX_DATACENTER_ID);
    }

    @Test
    @DisplayName("nextId 位结构：workerId 占 bit12-16，datacenterId 占 bit17-21")
    void testNextIdBitLayout() {
        IdWorker worker = new IdWorker(3, 5);
        long id = worker.nextId();
        assertEquals(3L, (id >> 12) & MAX_WORKER_ID);
        assertEquals(5L, (id >> 17) & MAX_DATACENTER_ID);
    }

    @Test
    @DisplayName("同一毫秒内多次取号：严格递增且全局唯一")
    void testSequenceUniqueAndMonotonic() {
        IdWorker worker = new IdWorker(7, 9);
        Set<Long> ids = new HashSet<>();
        long prev = Long.MIN_VALUE;
        for (int i = 0; i < 5000; i++) {
            long id = worker.nextId();
            assertTrue(id > prev, "nextId 应单调递增");
            assertTrue(ids.add(id), "nextId 不应重复");
            prev = id;
        }
        assertEquals(5000, ids.size());
    }

    @Test
    @DisplayName("getDatacenterId 读取 -Dsnowflake.datacenter.id；越界抛异常")
    void testDatacenterFromSystemProperty() {
        System.setProperty(PROP, "7");
        assertEquals(7L, IdWorker.getDatacenterId(MAX_DATACENTER_ID));

        System.setProperty(PROP, String.valueOf(MAX_DATACENTER_ID + 1));
        assertThrows(IllegalArgumentException.class,
                () -> IdWorker.getDatacenterId(MAX_DATACENTER_ID));
    }

    @Test
    @DisplayName("未配置 datacenter 属性时按 MAC/PID 推导，结果必在 [0,max] 内")
    void testDatacenterFallback() {
        System.clearProperty(PROP);
        long id = IdWorker.getDatacenterId(MAX_DATACENTER_ID);
        assertTrue(id >= 0 && id <= MAX_DATACENTER_ID, "datacenterId 越界: " + id);
    }

    @Test
    @DisplayName("getMaxWorkerId 同输入稳定且落在 [0,max]")
    void testGetMaxWorkerId() {
        long first = IdWorker.getMaxWorkerId(2, MAX_WORKER_ID);
        long second = IdWorker.getMaxWorkerId(2, MAX_WORKER_ID);
        assertEquals(first, second);
        assertTrue(first >= 0 && first <= MAX_WORKER_ID, "workerId 越界: " + first);
    }
}
