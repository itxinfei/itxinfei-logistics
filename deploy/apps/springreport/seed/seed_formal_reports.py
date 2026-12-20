#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""心飞物流 TMS —— 13 张「正式 Excel 报表」定义（数据文件，由 seed_formal_report.py 消费）。

字段结构：
    "key": {
        "tpl_code": 报表标识（report_tpl.tpl_code，全局唯一）
        "tpl_name": 报表名称（列表页显示）
        "title":    表内首行标题（合并单元格，尽量 ≤6 字，长了 PDF 会换行叠字）
        "ds_name":  数据集名（report_tpl_dataset.dataset_name，${ds.field} 里的 ds）
        "sql":      数据集 SQL，字段顺序必须与 columns 一致
        "columns":  [(表头, 字段, 列宽px [, 数字格式])]
    }

视图口径见 sql/20261215_report_views.sql；0 行的视图（成本/异常/分拨仓）业务数据
还没产生，报表会显示空表，属正常。
"""

REPORTS = {
    "order_detail": {
        "tpl_code": "XFTMS_RPT_ORDER_F",
        "tpl_name": "订单明细表(正式)",
        "title": "订单明细表",
        "ds_name": "order_detail",
        "sql": (
            "SELECT COALESCE(order_no,'-') AS order_no, status_name, customer_name, customer_phone, "
            "current_org_name, sender_city_name, receiver_city_name, amount, distance, DATE_FORMAT(create_time,'%Y-%m-%d %H:%i') AS create_time "
            "FROM v_rpt_order_detail ORDER BY create_time DESC"
        ),
        "columns": [
            ("订单号", "order_no", 132),
            ("状态", "status_name", 88),
            ("客户", "customer_name", 132),
            ("手机号", "customer_phone", 110),
            ("所属网点", "current_org_name", 120),
            ("发货市", "sender_city_name", 88),
            ("收货市", "receiver_city_name", 88),
            ("金额(元)", "amount", 88),
            ("距离(km)", "distance", 80),
            ("下单时间", "create_time", 140),
        ],
    },
    "task_detail": {
        "tpl_code": "XFTMS_RPT_TASK_F",
        "tpl_name": "运单任务明细(正式)",
        "title": "运单任务明细",
        "ds_name": "task_detail",
        "sql": (
            "SELECT trips_name, line_name, license_plate, status_name, loaded_weight, weight_utilization, "
            "DATE_FORMAT(plan_departure_time,'%Y-%m-%d %H:%i') AS plan_departure_time, DATE_FORMAT(actual_departure_time,'%Y-%m-%d %H:%i') AS actual_departure_time, arrival_delay_minutes, on_time_flag, "
            "start_org_name, end_org_name FROM v_rpt_task_detail ORDER BY create_time DESC"
        ),
        "columns": [
            ("车次", "trips_name", 190),
            ("线路", "line_name", 140),
            ("车牌", "license_plate", 124),
            ("状态", "status_name", 88),
            ("载重(kg)", "loaded_weight", 88),
            ("装载率", "weight_utilization", 76),
            ("计划发车", "plan_departure_time", 140),
            ("实际发车", "actual_departure_time", 140),
            ("延误(分)", "arrival_delay_minutes", 78),
            ("准时", "on_time_flag", 60),
            ("起点", "start_org_name", 150),
            ("终点", "end_org_name", 150),
        ],
    },
    "receivable": {
        "tpl_code": "XFTMS_RPT_RECEIVABLE_F",
        "tpl_name": "应收账单表(正式)",
        "title": "应收账单表",
        "ds_name": "receivable",
        "sql": (
            "SELECT bill_no, customer_name, period_month, order_count, total_amount, invoiced_amount, "
            "uninvoiced_amount, period_start, period_end FROM v_rpt_receivable_bill ORDER BY period_month DESC"
        ),
        "columns": [
            ("账单号", "bill_no", 140),
            ("客户", "customer_name", 140),
            ("账期", "period_month", 84),
            ("单量", "order_count", 72),
            ("应收(元)", "total_amount", 96),
            ("已开票(元)", "invoiced_amount", 100),
            ("未开票(元)", "uninvoiced_amount", 100),
            ("起始", "period_start", 96, "yyyy-MM-dd"),
            ("截止", "period_end", 96, "yyyy-MM-dd"),
        ],
    },
    "cost_monthly": {
        "tpl_code": "XFTMS_RPT_COST_F",
        "tpl_name": "成本月报表(正式)",
        "title": "成本月报表",
        "ds_name": "cost_monthly",
        "sql": (
            "SELECT period_month, cost_type, cost_count, amount_sum, amount_avg "
            "FROM v_rpt_cost_monthly ORDER BY period_month DESC"
        ),
        "columns": [
            ("账期", "period_month", 84),
            ("成本类型", "cost_type", 110),
            ("笔数", "cost_count", 72),
            ("金额合计(元)", "amount_sum", 110),
            ("单笔均值(元)", "amount_avg", 110),
        ],
    },
    "customer_volume": {
        "tpl_code": "XFTMS_RPT_CUSTOMER_F",
        "tpl_name": "客户货量表(正式)",
        "title": "客户货量表",
        "ds_name": "customer_volume",
        "sql": (
            "SELECT period_month, customer_name, customer_phone, order_count, amount_sum, amount_avg, "
            "received_count, failed_count, DATE_FORMAT(last_order_time,'%Y-%m-%d %H:%i') AS last_order_time FROM v_rpt_customer_volume ORDER BY amount_sum DESC"
        ),
        "columns": [
            ("账期", "period_month", 84),
            ("客户", "customer_name", 140),
            ("手机号", "customer_phone", 110),
            ("单量", "order_count", 72),
            ("金额(元)", "amount_sum", 96),
            ("单均(元)", "amount_avg", 80),
            ("已签收", "received_count", 80),
            ("失败", "failed_count", 64),
            ("最近下单", "last_order_time", 140),
        ],
    },
    "exception_monthly": {
        "tpl_code": "XFTMS_RPT_EXCEPTION_F",
        "tpl_name": "异常月报表(正式)",
        "title": "异常月报表",
        "ds_name": "exception_monthly",
        "sql": (
            "SELECT period_month, exception_type, handle_status_name, exception_count, handled_count, "
            "pending_count, avg_handle_minutes, exception_rate FROM v_rpt_exception_monthly "
            "ORDER BY period_month DESC"
        ),
        "columns": [
            ("账期", "period_month", 84),
            ("异常类型", "exception_type", 110),
            ("处理状态", "handle_status_name", 90),
            ("异常数", "exception_count", 80),
            ("已处理", "handled_count", 80),
            ("待处理", "pending_count", 80),
            ("平均处理(分)", "avg_handle_minutes", 100),
            ("异常率(%)", "exception_rate", 88),
        ],
    },
    "station_daily": {
        "tpl_code": "XFTMS_RPT_STATION_F",
        "tpl_name": "网点日报表(正式)",
        "title": "网点日报表",
        "ds_name": "station_daily",
        "sql": (
            "SELECT stat_date, org_name, task_count, pending_count, processing_count, completed_count, "
            "cancelled_count, avg_duration_minutes, signed_count FROM v_rpt_station_daily "
            "ORDER BY stat_date DESC, task_count DESC"
        ),
        "columns": [
            ("日期", "stat_date", 96, "yyyy-MM-dd"),
            ("网点", "org_name", 140),
            ("任务数", "task_count", 80),
            ("待处理", "pending_count", 80),
            ("处理中", "processing_count", 80),
            ("已完成", "completed_count", 80),
            ("已取消", "cancelled_count", 80),
            ("平均时长(分)", "avg_duration_minutes", 100),
            ("已签收", "signed_count", 80),
        ],
    },
    "driver_performance": {
        "tpl_code": "XFTMS_RPT_DRIVER_F",
        "tpl_name": "司机绩效表(正式)",
        "title": "司机绩效表",
        "ds_name": "driver_performance",
        "sql": (
            "SELECT period_month, driver_name, job_count, completed_count, reassigned_count, "
            "cancelled_count, avg_transit_minutes, avg_delay_minutes, settle_amount "
            "FROM v_rpt_driver_performance ORDER BY job_count DESC"
        ),
        "columns": [
            ("账期", "period_month", 84),
            ("司机", "driver_name", 110),
            ("任务数", "job_count", 80),
            ("完成", "completed_count", 64),
            ("改派", "reassigned_count", 64),
            ("取消", "cancelled_count", 64),
            ("平均在途(分)", "avg_transit_minutes", 100),
            ("平均延误(分)", "avg_delay_minutes", 100),
            ("结算金额(元)", "settle_amount", 110),
        ],
    },
    "truck_online": {
        "tpl_code": "XFTMS_RPT_TRUCK_ONLINE_F",
        "tpl_name": "车辆在线表(正式)",
        "title": "车辆在线表",
        "ds_name": "truck_online",
        "sql": (
            "SELECT license_plate, truck_type_name, truck_status, online_status, conn_state, "
            "minutes_since_report, DATE_FORMAT(report_time,'%Y-%m-%d %H:%i') AS report_time, longitude, latitude FROM v_rpt_truck_online "
            "ORDER BY minutes_since_report DESC"
        ),
        "columns": [
            ("车牌", "license_plate", 110),
            ("车型", "truck_type_name", 96),
            ("车辆状态", "truck_status", 90),
            ("在线状态", "online_status", 90),
            ("连接状态", "conn_state", 90),
            ("距上次上报(分)", "minutes_since_report", 110),
            ("上报时间", "report_time", 140),
            ("经度", "longitude", 90),
            ("纬度", "latitude", 90),
        ],
    },
    "task_timeliness": {
        "tpl_code": "XFTMS_RPT_TIMELINESS_F",
        "tpl_name": "线路时效表(正式)",
        "title": "线路时效表",
        "ds_name": "task_timeliness",
        "sql": (
            "SELECT plan_date, line_name, task_count, completed_count, on_time_count, late_count, "
            "on_time_rate, avg_delay_minutes, max_delay_minutes FROM v_rpt_task_timeliness "
            "ORDER BY plan_date DESC, late_count DESC"
        ),
        "columns": [
            ("计划日期", "plan_date", 96, "yyyy-MM-dd"),
            ("线路", "line_name", 150),
            ("任务数", "task_count", 80),
            ("完成", "completed_count", 64),
            ("准时", "on_time_count", 64),
            ("延误", "late_count", 64),
            ("准时率(%)", "on_time_rate", 90),
            ("平均延误(分)", "avg_delay_minutes", 100),
            ("最大延误(分)", "max_delay_minutes", 100),
        ],
    },
    "warehouse_daily": {
        "tpl_code": "XFTMS_RPT_WAREHOUSE_F",
        "tpl_name": "分拨仓日报表(正式)",
        "title": "分拨仓日报表",
        "ds_name": "warehouse_daily",
        "sql": (
            "SELECT stat_date, intake_count, piece_count, gross_weight, sort_count, handover_count, "
            "handover_weight FROM v_rpt_warehouse_daily ORDER BY stat_date DESC"
        ),
        "columns": [
            ("日期", "stat_date", 96, "yyyy-MM-dd"),
            ("入库票数", "intake_count", 90),
            ("件数", "piece_count", 72),
            ("毛重(kg)", "gross_weight", 96),
            ("分拣数", "sort_count", 80),
            ("交接数", "handover_count", 80),
            ("交接重量(kg)", "handover_weight", 100),
        ],
    },
    "truck_performance": {
        "tpl_code": "XFTMS_RPT_TRUCK_PERF_F",
        "tpl_name": "车辆绩效表(正式)",
        "title": "车辆绩效表",
        "ds_name": "truck_performance",
        "sql": (
            "SELECT license_plate, truck_type_name, task_count, completed_count, cancelled_count, "
            "avg_weight_utilization, avg_volume_utilization, total_loaded_weight, avg_delay_minutes, "
            "DATE_FORMAT(last_arrival_time,'%Y-%m-%d %H:%i') AS last_arrival_time FROM v_rpt_truck_performance ORDER BY task_count DESC"
        ),
        "columns": [
            ("车牌", "license_plate", 110),
            ("车型", "truck_type_name", 96),
            ("任务数", "task_count", 80),
            ("完成", "completed_count", 64),
            ("取消", "cancelled_count", 64),
            ("平均装载率", "avg_weight_utilization", 100),
            ("平均体积利用率", "avg_volume_utilization", 116),
            ("累计载重(kg)", "total_loaded_weight", 110),
            ("平均延误(分)", "avg_delay_minutes", 100),
            ("最近到达", "last_arrival_time", 140),
        ],
    },
    # FEAT-003：报价单台账。口径见 v_rpt_quotation——只出报价单头 + total_amount（明细合计快照），
    # 明细行不参与计费，不在报表里重复展开。已转协议的透出 agreement_id 便于和协议价对账。
    "quotation": {
        "tpl_code": "XFTMS_RPT_QUOTATION_F",
        "tpl_name": "报价单台账(正式)",
        "title": "报价单台账",
        "ds_name": "quotation",
        "sql": (
            "SELECT quotation_no, customer_name, "
            "COALESCE(line_name,'不限') AS line_name, COALESCE(goods_type_name,'不限') AS goods_type_name, "
            "price_type_name, "
            "CASE WHEN weight_min IS NULL AND weight_max IS NULL THEN '不限' "
            "ELSE CONCAT(COALESCE(CAST(weight_min AS CHAR),''),'~',COALESCE(CAST(weight_max AS CHAR),'')) END AS weight_range, "
            "price, discount, effective_from, effective_to, total_amount, status_name, agreement_id, "
            "DATE_FORMAT(create_time,'%Y-%m-%d %H:%i') AS create_time "
            "FROM v_rpt_quotation ORDER BY create_time DESC"
        ),
        "columns": [
            ("报价单号", "quotation_no", 150),
            ("客户", "customer_name", 140),
            ("线路", "line_name", 130),
            ("货物类型", "goods_type_name", 100),
            ("计价方式", "price_type_name", 84),
            ("重量段(kg)", "weight_range", 96),
            ("单价(元)", "price", 88),
            ("折扣", "discount", 72),
            ("生效日期", "effective_from", 96, "yyyy-MM-dd"),
            ("失效日期", "effective_to", 96, "yyyy-MM-dd"),
            ("报价总额(元)", "total_amount", 100),
            ("状态", "status_name", 84),
            ("协议ID", "agreement_id", 90),
            ("创建时间", "create_time", 140),
        ],
    },
}
