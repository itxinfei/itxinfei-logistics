package com.itxinfei.logistics.common.gps;

/**
 * 装卸货候选事实（《93》§SPEC-3.6 第一级判定的输入单元）。
 *
 * <p><b>为什么不是「任务状态」而是「相位 + 地址」</b>：规格写「停留期间有 PICKUP/DELIVERED 状态订单」，
 * 但 work 的运输任务状态机是 {@code PENDING/PROCESSING/CONFIRM/COMPLETED/CANCELLED}（数字码），
 * 没有 PICKUP/DELIVERED 这两个值；真正稳定的业务信号是**任务的装货/卸货时间锚点落在停留区间内**，
 * 且对应地址距停留中心 ≤500m。因此这里承载的是由 work 侧推导出的相位（phase）与该相位的地址坐标。</p>
 *
 * <p>phase 取值与 {@link StayTypeClassifier} 的判定词表对齐：{@code PICKUP} / {@code DELIVERY}。</p>
 *
 * @param phase   相位：{@link #PHASE_PICKUP}（去装货/装货中）或 {@link #PHASE_DELIVERY}（去卸货/已送达）
 * @param taskId  来源运输任务ID（仅用于排查与日志，可为 null）
 * @param lng     该相位地址经度（WGS84）
 * @param lat     该相位地址纬度（WGS84）
 * @param orderNo 该任务归属的订单号（work 由 任务→运单→订单 解析 {@code oms_order.order_no}；
 *                解析不到为 null，供写入侧回填 iot_track_stay_point.related_order_id——
 *                该列口径是订单号字符串而非数字主键，见 DDL 注释）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record StayLoadCandidate(String phase, Long taskId, double lng, double lat, String orderNo) {

    /** 装货相位（classifier 判定词：PICKUP / 揽收 → LOADING） */
    public static final String PHASE_PICKUP = "PICKUP";

    /** 卸货相位（classifier 判定词：DELIVERY / DELIVERED / 签收 → UNLOADING） */
    public static final String PHASE_DELIVERY = "DELIVERY";

    /**
     * 兼容旧口径的四参构造（订单未解析时）。
     *
     * <p>保留它而不是给所有调用点补第五个参数：跨域数据是增强项，
     * 拿不到订单号的场景（老版本消费端、离线纯本地判定）仍应能产出候选。</p>
     */
    public StayLoadCandidate(String phase, Long taskId, double lng, double lat) {
        this(phase, taskId, lng, lat, null);
    }

    /** 是否有可用于距离判定的坐标 */
    public boolean hasCoordinate() {
        return !Double.isNaN(lng) && !Double.isNaN(lat);
    }
}
