package com.itxinfei.logistics.enums.transportorder;

import java.util.Collection;
import java.util.Objects;

/**
 * 父运单聚合展示态（ORD-05，《82》§PRD-3.3 aggregate_status）。
 *
 * <p>仅作父单展示冗余列，<b>不新增</b> {@link TransportOrderStatus} 枚举值，也不进 oms
 * {@code OrderStatus} 12 级状态机（《07》禁止新增第 13 个订单状态码）。取值含义：
 * 1 进行中 / 5 已签收 / 6 拒收 / 7 部分拒收（5、6 与运单状态同值，7 为派生展示值）。</p>
 */
public final class TransportAggregateStatus {

    /**
     * 进行中（任一子单未到终态）
     */
    public static final int IN_PROGRESS = 1;

    /**
     * 已签收（全部子单已签收）
     */
    public static final int RECEIVED = 5;

    /**
     * 拒收（全部子单拒收）
     */
    public static final int REJECTED = 6;

    /**
     * 部分拒收（子单全部终态，签收/拒收混合 → 父单展示"部分拒收"）
     */
    public static final int PARTIAL_REJECTED = 7;

    private TransportAggregateStatus() {
    }

    /**
     * 由子单状态集合计算父单聚合展示态：
     * 全部已签收→5；全部拒收→6；全部终态且签收/拒收都有→7（部分拒收）；其余→1（进行中）。
     *
     * @param childStatuses 子单运单状态（{@link TransportOrderStatus#getCode()}）
     * @return 聚合展示态码值；子单为空返回 null
     */
    public static Integer aggregate(Collection<Integer> childStatuses) {
        if (childStatuses == null || childStatuses.isEmpty()) {
            return null;
        }
        boolean allReceived = true;
        boolean allRejected = true;
        for (Integer status : childStatuses) {
            boolean received = Objects.equals(status, TransportOrderStatus.RECEIVED.getCode());
            boolean rejected = Objects.equals(status, TransportOrderStatus.REJECTED.getCode());
            if (!received) {
                allReceived = false;
            }
            if (!rejected) {
                allRejected = false;
            }
        }
        if (allReceived) {
            return RECEIVED;
        }
        if (allRejected) {
            return REJECTED;
        }
        boolean allFinal = childStatuses.stream().allMatch(s ->
                Objects.equals(s, TransportOrderStatus.RECEIVED.getCode())
                        || Objects.equals(s, TransportOrderStatus.REJECTED.getCode()));
        return allFinal ? PARTIAL_REJECTED : IN_PROGRESS;
    }
}
