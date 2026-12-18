package com.itxinfei.logistics.common.context;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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
}
