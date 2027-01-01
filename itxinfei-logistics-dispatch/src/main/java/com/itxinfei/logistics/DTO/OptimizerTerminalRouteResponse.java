package com.itxinfei.logistics.DTO;

import java.util.List;

/**
 * 末端 TSP 求解响应（optimizer → dispatch，镜像 optimizer 的 TerminalRouteSolveResponse）。
 *
 * <p>契约同 {@code com.itxinfei.logistics.optimizer.api.dto.TerminalRouteSolveResponse}：
 * {@code status} 为 SOLVED / FAILED；FAILED 是正常返回（HTTP 200），由 dispatch 降级本地贪心，
 * 不抛异常——对应《109》§SPEC-0「绝不因求解失败让排线失败」。</p>
 *
 * @param requestId      请求id（排查用）
 * @param tenantId       租户id
 * @param visitOrder     访问下标序列（第 0 位是起点）
 * @param totalMeters    总行驶距离（米）
 * @param engine         求解引擎
 * @param status         SOLVED / FAILED
 * @param message        结论说明
 * @param algorithm      算法码（4=OR-Tools 路由求解）
 * @param solveDurationMs 求解耗时（毫秒）
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public record OptimizerTerminalRouteResponse(
        String requestId,
        String tenantId,
        List<Integer> visitOrder,
        Long totalMeters,
        String engine,
        String status,
        String message,
        Integer algorithm,
        Long solveDurationMs
) {

    public static final String STATUS_SOLVED = "SOLVED";
    public static final String STATUS_FAILED = "FAILED";

    public boolean solved() {
        return STATUS_SOLVED.equalsIgnoreCase(status);
    }
}
