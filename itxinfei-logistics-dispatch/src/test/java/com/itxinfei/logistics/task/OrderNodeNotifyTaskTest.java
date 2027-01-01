package com.itxinfei.logistics.task;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 订单节点触达任务参数解析单测（MSG-02 扩面）。
 *
 * <p>只测纯函数 {@link OrderNodeNotifyTask#parseTenantIds}：Job 主流程要启 Spring 与
 * XXL-Job 运行时，收益不抵成本（同 {@code OpsAlertScanTaskTest} 口径）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class OrderNodeNotifyTaskTest {

    @Test
    @DisplayName("单个租户")
    void singleTenant() {
        assertEquals(List.of(1L), OrderNodeNotifyTask.parseTenantIds("tenantIds=1"));
    }

    @Test
    @DisplayName("多租户逗号分隔，允许空格；去重且保持顺序")
    void multipleTenantsDedupedInOrder() {
        assertEquals(List.of(1L, 2L, 3L),
                OrderNodeNotifyTask.parseTenantIds("tenantIds=1, 2,3,2"));
    }

    @Test
    @DisplayName("非法项（0、负数）忽略，不阻断合法项；非法字符会截断该段")
    void invalidPartsIgnored() {
        assertEquals(List.of(5L), OrderNodeNotifyTask.parseTenantIds("tenantIds=0,-1,5"));
        // 非数字字符会截断整段匹配，其后不再解析（与 opsAlertScanTask 同口径）
        assertTrue(OrderNodeNotifyTask.parseTenantIds("tenantIds=1,x,9").isEmpty());
    }

    @Test
    @DisplayName("缺参 / 空串 / 无 tenantIds 一律视为缺失（Job 会拒绝执行）")
    void missingParamRejected() {
        assertTrue(OrderNodeNotifyTask.parseTenantIds(null).isEmpty());
        assertTrue(OrderNodeNotifyTask.parseTenantIds("").isEmpty());
        assertTrue(OrderNodeNotifyTask.parseTenantIds("   ").isEmpty());
        assertTrue(OrderNodeNotifyTask.parseTenantIds("orgId=1").isEmpty());
    }

    @Test
    @DisplayName("大小写不敏感")
    void caseInsensitive() {
        assertEquals(List.of(1L), OrderNodeNotifyTask.parseTenantIds("TENANTIDS=1"));
    }
}
