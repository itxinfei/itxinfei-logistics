package com.itxinfei.logistics.common.context;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * TenantContextHolder 单测：ThreadLocal 写入读取清理、线程间隔离（防止线程池串租户）。
 */
@DisplayName("租户上下文")
class TenantContextHolderTest {

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("set 后 get 同值，clear 后为 null")
    void testSetGetClear() {
        assertNull(TenantContextHolder.getTenantId());
        TenantContextHolder.setTenantId(7L);
        assertEquals(7L, TenantContextHolder.getTenantId());
        TenantContextHolder.clear();
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("租户ID不跨线程泄漏：子线程看不到主线程设置")
    void testThreadIsolation() throws Exception {
        TenantContextHolder.setTenantId(9L);
        AtomicReference<Long> childSeen = new AtomicReference<>(999L);
        Thread t = new Thread(() -> childSeen.set(TenantContextHolder.getTenantId()));
        t.start();
        t.join();
        assertNull(childSeen.get());
    }
}
