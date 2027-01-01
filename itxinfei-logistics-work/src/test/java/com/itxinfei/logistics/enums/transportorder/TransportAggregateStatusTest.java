package com.itxinfei.logistics.enums.transportorder;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * ORD-05 父单聚合展示态纯函数单测（《82》§PRD-6.1：子单全签收→已签收，一拒收→部分拒收）。
 */
@DisplayName("TransportAggregateStatus 父单聚合展示态")
class TransportAggregateStatusTest {

    @Test
    @DisplayName("全部子单已签收 → 5 已签收")
    void allReceived() {
        Integer result = TransportAggregateStatus.aggregate(
                Arrays.asList(TransportOrderStatus.RECEIVED.getCode(), TransportOrderStatus.RECEIVED.getCode()));
        assertEquals(TransportAggregateStatus.RECEIVED, result);
    }

    @Test
    @DisplayName("全部子单拒收 → 6 拒收")
    void allRejected() {
        Integer result = TransportAggregateStatus.aggregate(
                Arrays.asList(TransportOrderStatus.REJECTED.getCode(), TransportOrderStatus.REJECTED.getCode()));
        assertEquals(TransportAggregateStatus.REJECTED, result);
    }

    @Test
    @DisplayName("1 张签收 + 1 张拒收（全部终态）→ 7 部分拒收")
    void partialRejected() {
        Integer result = TransportAggregateStatus.aggregate(
                Arrays.asList(TransportOrderStatus.RECEIVED.getCode(), TransportOrderStatus.REJECTED.getCode()));
        assertEquals(TransportAggregateStatus.PARTIAL_REJECTED, result);
    }

    @Test
    @DisplayName("存在未到终态的子单 → 1 进行中")
    void inProgress() {
        Integer result = TransportAggregateStatus.aggregate(
                Arrays.asList(TransportOrderStatus.RECEIVED.getCode(), TransportOrderStatus.LOADED.getCode()));
        assertEquals(TransportAggregateStatus.IN_PROGRESS, result);
    }

    @Test
    @DisplayName("无子单 → null")
    void empty() {
        assertNull(TransportAggregateStatus.aggregate(Collections.emptyList()));
        assertNull(TransportAggregateStatus.aggregate(null));
    }
}
