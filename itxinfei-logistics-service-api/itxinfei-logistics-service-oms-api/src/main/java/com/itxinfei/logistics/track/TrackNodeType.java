package com.itxinfei.logistics.track;

/**
 * 全链路轨迹节点类型（《112》§SPEC-2.2 / §SPEC-3.7，v1）。
 *
 * <p>规格列了 PICKUP / OUTLET_ARRIVED / PICKUP_COMPLETED / DELIVERED / GPS_POINT 等类型；
 * v1 按现网可取的数据源落地其中 6 种：业务时间线节点（下单 / 到自提点 / 核销签收 / 取消）
 * + GPS 轨迹点 + 停留点。缺失类型（如干线「网点入库」）受限于数据源未就绪
 * （无订单状态历史表、OUTLETS_WAREHOUSE 末端事件属 108 未落地），留待后续版本补。</p>
 *
 * <p><b>不要在此硬编码中文名以外的口径</b>：label 由 BFF 组装，便于后续随文案调整。</p>
 *
 * <p>放在 service-oms-api 而非各 BFF：客户侧与管理端返回同一种节点结构，
 * 必须共用同一套类型，避免两套口径漂移（管理端 2027-01-02 接入）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
public enum TrackNodeType {

    /** 订单创建（oms_order.create_time） */
    ORDER_CREATED,

    /** 到达自提点（oms_order.pickup_arrive_time，VLG-03） */
    OUTLET_ARRIVED,

    /** 签收 / 自取核销（oms_order.pickup_verify_time；送货上门的签收时间现网无字段） */
    DELIVERED,

    /** 已取消（oms_order.cancel_time） */
    CANCELLED,

    /** GPS 轨迹点（iot_truck_location） */
    GPS_POINT,

    /** 停留点（iot_track_stay_point，M7 识别；仅 duration ≥ 30 分钟入链，见《93》§SPEC-3.7） */
    STAY
}
