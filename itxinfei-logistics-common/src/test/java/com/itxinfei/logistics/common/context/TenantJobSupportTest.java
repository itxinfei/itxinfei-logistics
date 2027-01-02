package com.itxinfei.logistics.common.context;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TenantJobSupport} 单测（C4 Step 3）。
 *
 * <p>口径：有租户上下文恒可执行；无上下文时非严格保持历史行为（放行），严格模式必须跳过，
 * 防止定时任务带着租户 0 扫全库。</p>
 */
class TenantJobSupportTest {

    @AfterEach
    void tearDown() {
        TenantResolver.init(false);
        TenantContextHolder.clear();
    }

    @Test
    void canRunWithContextReturnsTrue() {
        TenantContextHolder.setTenantId(1L);
        assertTrue(TenantJobSupport.canRun("anyTask"));
    }

    @Test
    void canRunWithoutContextNonStrictKeepsLegacyBehaviour() {
        TenantResolver.init(false);
        assertTrue(TenantJobSupport.canRun("anyTask"));
    }

    @Test
    void canRunWithoutContextStrictSkips() {
        TenantResolver.init(true);
        assertFalse(TenantJobSupport.canRun("anyTask"));
    }

    @Test
    void parseTenantIdsBlankReturnsEmpty() {
        assertTrue(TenantJobSupport.parseTenantIds(null).isEmpty());
        assertTrue(TenantJobSupport.parseTenantIds("").isEmpty());
        assertTrue(TenantJobSupport.parseTenantIds("   ").isEmpty());
    }

    @Test
    void parseTenantIdsSingleAndMultiple() {
        assertEquals(List.of(1L), TenantJobSupport.parseTenantIds("tenantIds=1"));
        assertEquals(List.of(1L, 2L, 3L), TenantJobSupport.parseTenantIds("tenantIds=1,2 , 3"));
    }

    @Test
    void parseTenantIdsDedupesKeepingOrder() {
        // 保持出现顺序去重，不是排序
        assertEquals(List.of(2L, 1L), TenantJobSupport.parseTenantIds("tenantIds=2,1,2"));
    }

    @Test
    void parseTenantIdsIgnoresZeroNegativeAndIllegalParts() {
        // 0 / 负数可解析但被过滤，合法项照常保留
        assertEquals(List.of(2L), TenantJobSupport.parseTenantIds("tenantIds=0,-1,2"));
        // 段内出现非数字字符（x）即截断，只保留此前已解析的部分（与历史各 Job 口径一致）
        assertEquals(List.of(1L), TenantJobSupport.parseTenantIds("tenantIds=1,x,9"));
    }

    @Test
    void parseTenantIdsAlongsideOtherParams() {
        assertEquals(List.of(1L), TenantJobSupport.parseTenantIds("limit=200 tenantIds=1"));
        // 换行分隔时 period 的值不会被误并进租户列表
        assertEquals(List.of(1L), TenantJobSupport.parseTenantIds("tenantIds=1\nperiod=2026-12"));
    }

    @Test
    void parseTenantIdsAbsentOrAllIllegalReturnsEmpty() {
        assertTrue(TenantJobSupport.parseTenantIds("limit=200").isEmpty());
        assertTrue(TenantJobSupport.parseTenantIds("tenantIds=x,y").isEmpty());
    }
}
