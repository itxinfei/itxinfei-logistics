package com.itxinfei.logistics.optimizer.api.dto;

import java.util.List;

/**
 * 末端路径（TSP）求解响应。
 *
 * <p>{@code visitOrder} 是 {@code pointIds} 的下标访问序列：开放路线以起点开头、以最后一个停靠点结束；
 * 闭环路线以起点开头并回到起点。总距离单位米。</p>
 *
 * <p>{@code status} 三态：SOLVED=求解成功；FAILED=引擎不可用/无解（调用方必须降级本地贪心）。
 * 求解失败也用 HTTP 200 返回，避免调用方把「降级」当成「报错」处理两次。</p>
 */
public record TerminalRouteSolveResponse(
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

    /** 算法码：4=OR-Tools 路由求解（与 terminal_route_snapshot.algorithm 口径一致，新增只追加） */
    public static final int ALGORITHM_OR_TOOLS = 4;
}
