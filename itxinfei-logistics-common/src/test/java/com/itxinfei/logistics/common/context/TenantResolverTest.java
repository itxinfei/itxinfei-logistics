package com.itxinfei.logistics.common.context;

import com.itxinfei.logistics.common.exception.MissingTenantException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C4 Step 3 租户解析单测：头优先、上下文兜底、严格模式缺租户/非法租户抛异常（不再静默 0）。
 */
@DisplayName("租户解析")
class TenantResolverTest {

    @AfterEach
    void tearDown() {
        // 每个用例恢复非严格 + 清空线程上下文，避免用例间互相污染
        TenantResolver.init(false);
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("无上下文：非严格回落 0，严格抛 MissingTenantException(code=403)")
    void missingTenant() {
        assertFalse(TenantResolver.hasTenantContext());
        assertEquals(0L, TenantResolver.getTenantId());

        TenantResolver.init(true);
        MissingTenantException ex = assertThrows(MissingTenantException.class, TenantResolver::getTenantId);
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("租户"));
    }

    @Test
    @DisplayName("上下文有租户：直接采用，且优先于回落")
    void contextTenant() {
        TenantContextHolder.setTenantId(88L);
        assertTrue(TenantResolver.hasTenantContext());
        assertEquals(88L, TenantResolver.getTenantId());

        TenantResolver.init(true);
        assertEquals(88L, TenantResolver.getTenantId());
    }

    @Test
    @DisplayName("上下文为 0 视为缺失：非严格回落 0，严格拒绝")
    void zeroContextTreatedAsMissing() {
        TenantContextHolder.setTenantId(0L);
        assertFalse(TenantResolver.hasTenantContext());

        TenantResolver.init(true);
        assertThrows(MissingTenantException.class, TenantResolver::getTenantId);
    }
}
