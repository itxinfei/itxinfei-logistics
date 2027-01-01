package com.itxinfei.logistics.DTO;

import java.util.List;

/**
 * 末端 TSP 求解请求（dispatch → optimizer，镜像 optimizer 的 SolveTerminalRouteRequest）。
 *
 * <p>optimizer 没有独立的 *-api 模块，跨服务只能像 {@code NettyAlarmFeign} 那样各端自带 DTO；
 * 这里逐字段对齐 {@code com.itxinfei.logistics.optimizer.api.dto.SolveTerminalRouteRequest}，
 * 字段名即 JSON 契约，改动需两端同步。</p>
 *
 * @param tenantId     租户id
 * @param pointIds     停靠点标识（仅用于排查回显，求解只看矩阵）
 * @param matrixMeters 距离矩阵（米，允许不对称）
 * @param depotIndex   起点下标
 * @param timeLimitMs  求解时间上限（毫秒，可空走 optimizer 默认）
 * @param closedRoute  是否闭环（末端派送为开放路线，固定 false）
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public record OptimizerTerminalRouteRequest(
        String tenantId,
        List<String> pointIds,
        long[][] matrixMeters,
        Integer depotIndex,
        Integer timeLimitMs,
        Boolean closedRoute
) {
}
