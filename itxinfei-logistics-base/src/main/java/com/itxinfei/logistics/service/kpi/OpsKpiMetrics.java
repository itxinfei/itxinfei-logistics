package com.itxinfei.logistics.service.kpi;

/**
 * 运营度量指标编码与口径常量（批 0 · 0.1 埋点）。
 *
 * <p>口径真源《55-功能需求详细规格》附录 B.1 / B.1.1（D-71）；本常量只做编码与展示元数据，
 * 不复制口径文字之外的规则。新增指标必须先入《55》附录 B.1.1 才能进看板（D-71 硬约束）。</p>
 *
 * <p>命名口径订正（Q-Y26/Q-Y27）：「结算差异率」即<b>结算准确率</b>（对账差异笔数占比）；
 * 「调度时长」即<b>调度响应时长</b>。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public final class OpsKpiMetrics {

    private OpsKpiMetrics() {
    }

    // ------------------------------------------------------------------
    // 已注册指标（第一批：oms 域可直接取数）
    // ------------------------------------------------------------------

    /** 下单量：当日成功入库订单数（oms_order.create_time 落库计数） */
    public static final String ORDER_CREATED_COUNT = "order_created_count";
    /** 异常单数：当日登记的订单异常条数（oms_order_exception 按创建日） */
    public static final String EXCEPTION_ORDER_COUNT = "exception_order_count";
    /** 异常平均处理时长（分钟）：当日处理完成的异常单 create_time→handle_time 均值 */
    public static final String EXCEPTION_HANDLE_AVG_MIN = "exception_handle_avg_min";
    /**
     * 异常率（%）：当日异常单数 ÷ 当日订单总数（《55》附录 B.1.1）。
     * 分母取 oms_order 当日 create_time 入库数，分子取 oms_order_exception 当日 create_time 登记数；
     * 两者都按租户分组，故比率不会跨租户混合。
     */
    public static final String EXCEPTION_RATE = "exception_rate";

    // ------------------------------------------------------------------
    // 待接入指标（后续批次补数据源后启用；启用前页面显示「未采集」）
    // ------------------------------------------------------------------

    /**
     * 状态机一致性（笔）：跨端状态不一致的工单数，越低越好（《55》附录 B.1，目标 0）。
     * 依赖跨端同步桥（硬事实 6），当前无数据源，页面显「未采集」。
     */
    public static final String STATUS_CONSISTENCY = "status_consistency";
    /**
     * 合规红线完成率（%）：FR-30/31/36 三项 P0 合规硬闸口完成率（《55》附录 B.1，目标 100%）。
     * 无数据源，页面显「未采集」。
     */
    public static final String COMPLIANCE_GATE_RATE = "compliance_gate_rate";

    /** 空驶趟次率（%）：loading_status=1 趟次 ÷ 在途总趟次（work_task_transport，RPT-06 同口径） */
    public static final String EMPTY_TRIP_RATE = "empty_trip_rate";
    /** 装载率（%）：planned/loaded weight/volume 口径（work_task_transport + base_truck 核载） */
    public static final String LOADING_RATE = "loading_rate";
    /** 运输任务准时率（%）：准时到达趟次 ÷ 应付趟次（work_task_transport） */
    public static final String ONTIME_RATE = "ontime_rate";
    /** 调度响应时长（分钟）：订单创建 → 生成首个运输任务（work_task_transport.create_time，同库只读） */
    public static final String DISPATCH_RESPONSE_MIN = "dispatch_response_min";
    /** 查单成功率（%）：客户查单成功 ÷ 查单总数（base_trace_query_log，web-customer 埋点上报） */
    public static final String TRACE_QUERY_SUCCESS_RATE = "trace_query_success_rate";
    /**
     * 结算准确率（%）：对账差异笔数 ÷ 对账总笔数，<b>越低越好</b>（《55》附录 B.1 目标 ≤0.5%）。
     * 数据源 oms_freight_bill.diff_flag（确认时落库；NULL=未产生对账结论，不计入分母）。
     */
    public static final String SETTLEMENT_ACCURACY_RATE = "settlement_accuracy_rate";
    /** 对账工时（小时）：账单创建 → 确认时长均值（oms_freight_bill.create_time→confirm_time） */
    public static final String RECONCILE_AVG_HOURS = "reconcile_avg_hours";

    /** 指标中文名（月报/看板展示用） */
    public static String nameOf(String code) {
        if (code == null) {
            return "";
        }
        switch (code) {
            case ORDER_CREATED_COUNT:
                return "下单量";
            case EXCEPTION_ORDER_COUNT:
                return "异常单数";
            case EXCEPTION_HANDLE_AVG_MIN:
                return "异常平均处理时长";
            case EXCEPTION_RATE:
                return "异常率";
            case STATUS_CONSISTENCY:
                return "状态机一致性";
            case COMPLIANCE_GATE_RATE:
                return "合规红线";
            case EMPTY_TRIP_RATE:
                return "空驶趟次率";
            case LOADING_RATE:
                return "装载率";
            case ONTIME_RATE:
                return "运输任务准时率";
            case DISPATCH_RESPONSE_MIN:
                return "调度响应时长";
            case TRACE_QUERY_SUCCESS_RATE:
                return "查单成功率";
            case SETTLEMENT_ACCURACY_RATE:
                return "结算准确率";
            case RECONCILE_AVG_HOURS:
                return "对账工时";
            default:
                return code;
        }
    }

    /** 指标单位（null 表示比率/无量纲，展示层自行补 %） */
    public static String unitOf(String code) {
        if (code == null) {
            return null;
        }
        switch (code) {
            case ORDER_CREATED_COUNT:
            case EXCEPTION_ORDER_COUNT:
            case STATUS_CONSISTENCY:
                return "笔";
            case EXCEPTION_HANDLE_AVG_MIN:
            case DISPATCH_RESPONSE_MIN:
                return "分钟";
            case RECONCILE_AVG_HOURS:
                return "小时";
            case EMPTY_TRIP_RATE:
            case LOADING_RATE:
            case ONTIME_RATE:
            case TRACE_QUERY_SUCCESS_RATE:
            case SETTLEMENT_ACCURACY_RATE:
            case EXCEPTION_RATE:
            case COMPLIANCE_GATE_RATE:
                return "%";
            default:
                return null;
        }
    }
}
