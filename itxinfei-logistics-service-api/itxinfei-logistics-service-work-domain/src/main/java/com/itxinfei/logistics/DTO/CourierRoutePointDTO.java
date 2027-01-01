package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;

/**
 * 末端路线停靠点（《109》§4.3 / 末端 TSP 重算）。
 *
 * <p>用途：① netty 判定快递员是否偏离计划路线（连续 N 个轨迹点离计划走廊 &gt; 500m → 触发重排）；
 * ② dispatch TerminalRouteSolver 用它构造求解输入（坐标 + 顺序）。</p>
 *
 * <p>坐标来源：任务所属网点 {@code sys_org.longitude/latitude}。网点未维护坐标时
 * lat/lng 为 null，由调用方跳过该点（不参与求解），不阻断整条路线。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
public class CourierRoutePointDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 取派件任务id */
    private Long taskId;

    /** 关联订单id */
    private Long orderId;

    /** 任务类型：1取件 2派件 */
    private Integer taskType;

    /** 任务状态（1待执行 2进行中 3待确认） */
    private Integer status;

    /** 当前末端路线顺序号（1起；NULL=未排线，排在最后） */
    private Integer seq;

    /** 所属网点id */
    private Long orgId;

    /** 所属网点名称 */
    private String orgName;

    /** 网点经度（口径随 sys_org，未维护为 null） */
    private String lng;

    /** 网点纬度（口径随 sys_org，未维护为 null） */
    private String lat;
}
