package com.itxinfei.logistics.DTO;

import java.util.List;

/**
 * 单个停留窗口的装卸货上下文（《93》§SPEC-3.6）。
 *
 * <p>只回分类器需要的事实：候选相位 + 该相位地址 + 是否落在网点覆盖范围。
 * 不回订单、客户、机构名称等业务字段——消费端（netty/base）只需要够判定装卸与疑似等装货。</p>
 *
 * @param start       窗口起点（原样回显，供调用方按位对齐）
 * @param end         窗口终点（原样回显）
 * @param nearStation 停留中心 500m 内是否存在网点/自提点（org_type ∈ {4,5}）
 * @param candidates  装/卸候选（可空；相位由任务时间锚点推导）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record StayLoadWindowResult(String start, String end,
                                  boolean nearStation, List<Candidate> candidates) {

    /**
     * 一条装/卸候选。
     *
     * @param phase   相位：PICKUP / DELIVERY
     * @param taskId  来源运输任务ID
     * @param lng     该相位地址经度（WGS84）；缺坐标时为 null
     * @param lat     该相位地址纬度（WGS84）；缺坐标时为 null
     * @param orderNo 该任务归属订单号（{@code oms_order.order_no}）；任务未挂运单时为 null
     *                （供写入侧回填 related_order_id，该列存订单号字符串）
     */
    public record Candidate(String phase, Long taskId, Double lng, Double lat, String orderNo) {

        /** 兼容旧口径（无订单解析）：等价于 orderNo=null */
        public Candidate(String phase, Long taskId, Double lng, Double lat) {
            this(phase, taskId, lng, lat, null);
        }
    }
}
