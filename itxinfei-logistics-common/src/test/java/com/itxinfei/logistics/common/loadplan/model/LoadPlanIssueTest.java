package com.itxinfei.logistics.common.loadplan.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 配载异常项单测：of 工厂逐字段组装、可空字段缺省为 null。
 */
@DisplayName("配载异常项")
class LoadPlanIssueTest {

    @Test
    @DisplayName("of 工厂组装类型/说明/订单/车辆")
    void ofFactoryAssemblesFields() {
        LoadPlanIssue issue = LoadPlanIssue.of(
                LoadPlanIssueType.OVERLOAD_WEIGHT, "车辆 42 超载 3.5 吨", "ORD-1001", 42L);

        assertEquals(LoadPlanIssueType.OVERLOAD_WEIGHT, issue.getType());
        assertEquals("车辆 42 超载 3.5 吨", issue.getMessage());
        assertEquals("ORD-1001", issue.getOrderId());
        assertEquals(42L, issue.getTruckId());
    }

    @Test
    @DisplayName("车辆维度原因 orderId 允许为空")
    void ofFactoryAllowsNullOrderId() {
        LoadPlanIssue issue = LoadPlanIssue.of(
                LoadPlanIssueType.OVERLOAD_VOLUME, "体积超限 2.0m³", null, 7L);

        assertNull(issue.getOrderId());
        assertEquals(7L, issue.getTruckId());
    }

    @Test
    @DisplayName("货量维度原因 truckId 允许为空")
    void ofFactoryAllowsNullTruckId() {
        LoadPlanIssue issue = LoadPlanIssue.of(
                LoadPlanIssueType.OVERSIZE_SINGLE_ORDER, "单件超重", "ORD-2002", null);

        assertNull(issue.getTruckId());
        assertEquals("ORD-2002", issue.getOrderId());
    }
}
