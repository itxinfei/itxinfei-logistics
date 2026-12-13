package com.itxinfei.logistics.common.loadplan.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LoadPlanResult 单测：empty() 语义与 Lombok @Builder.Default 在 builder 路径下不丢空列表。
 */
@DisplayName("配载求解结果")
class LoadPlanResultTest {

    @Test
    @DisplayName("empty()：feasible=true、两个列表为空非 null、未分配数 0")
    void testEmpty() {
        LoadPlanResult result = LoadPlanResult.empty();
        assertTrue(result.isFeasible());
        assertNotNull(result.getBins());
        assertNotNull(result.getIssues());
        assertTrue(result.getBins().isEmpty());
        assertTrue(result.getIssues().isEmpty());
        assertEquals(0, result.getUnassignedCount());
    }

    @Test
    @DisplayName("@Builder.Default：builder 构建时列表初始化为空 ArrayList")
    void testBuilderDefaults() {
        LoadPlanResult result = LoadPlanResult.builder()
                .feasible(false)
                .unassignedCount(2)
                .build();
        assertNotNull(result.getBins());
        assertNotNull(result.getIssues());
        assertTrue(result.getBins().isEmpty());
        assertTrue(result.getIssues().isEmpty());
        assertEquals(2, result.getUnassignedCount());
    }

    @Test
    @DisplayName("setter/getter 往返")
    void testAccessors() {
        LoadPlanResult result = new LoadPlanResult();
        result.setFeasible(true);
        result.setUnassignedCount(3);
        assertTrue(result.isFeasible());
        assertEquals(3, result.getUnassignedCount());
    }
}
