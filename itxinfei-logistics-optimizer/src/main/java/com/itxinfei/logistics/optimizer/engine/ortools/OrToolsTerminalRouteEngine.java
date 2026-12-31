package com.itxinfei.logistics.optimizer.engine.ortools;

import com.google.ortools.Loader;
import com.google.ortools.constraintsolver.FirstSolutionStrategy;
import com.google.ortools.constraintsolver.LocalSearchMetaheuristic;
import com.google.ortools.constraintsolver.RoutingIndexManager;
import com.google.ortools.constraintsolver.RoutingModel;
import com.google.ortools.constraintsolver.RoutingSearchParameters;
import com.google.ortools.constraintsolver.main;
import com.google.protobuf.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * OR-Tools 末端路径（TSP）求解引擎（《109》§SPEC-3）。
 *
 * <p>模型：单车辆、单起点。开放路线用「虚拟终点」实现——新增一个与起点同坐标的节点，
 * 只作为 end depot（{@code RoutingIndexManager(n, 1, start, end)}），且「任意点 → 虚拟终点」
 * 成本为 0，于是总成本恰好等于开放路径的行驶距离；闭环则直接 end=start。</p>
 *
 * <p>无解/原生库不可用不抛异常，返回 {@link RouteSolution#feasible()}=false，由调用方降级本地贪心，
 * 绝不因为求解失败让末端排线整体失败（《109》§SPEC-0 硬性要求）。</p>
 */
@Component
public class OrToolsTerminalRouteEngine {

    private static final Logger log = LoggerFactory.getLogger(OrToolsTerminalRouteEngine.class);

    /** 点上限：与 SolveTerminalRouteRequest 校验一致 */
    public static final int MAX_POINTS = 50;

    /** 单次求解默认时间上限（毫秒） */
    public static final int DEFAULT_TIME_LIMIT_MS = 2_000;

    /** 硬上限：调用方传超大值会把请求线程钉死 */
    public static final int MAX_TIME_LIMIT_MS = 30_000;

    /** 求解结果（访问下标序列 + 总距离米） */
    public record RouteSolution(List<Integer> visitOrder, long totalMeters, boolean feasible,
                                String message) {

        static RouteSolution failed(String message) {
            return new RouteSolution(List.of(), 0L, false, message);
        }
    }

    private final OrToolsRuntimeProbe runtimeProbe;

    public OrToolsTerminalRouteEngine(OrToolsRuntimeProbe runtimeProbe) {
        this.runtimeProbe = runtimeProbe;
    }

    /**
     * 求解 TSP。
     *
     * @param pointCount  点数（不含虚拟终点）
     * @param matrixMeters 距离矩阵（米，支持不对称）
     * @param depotIndex  起点下标
     * @param closedRoute 是否闭环（回到起点）
     * @param timeLimitMs 求解时间上限（毫秒）
     */
    public RouteSolution solve(int pointCount, long[][] matrixMeters, int depotIndex,
                               boolean closedRoute, Integer timeLimitMs) {
        OrToolsRuntimeProbe.ProbeResult probe = runtimeProbe.probe();
        if (!probe.available()) {
            return RouteSolution.failed("OR-Tools 不可用: " + probe.status() + " - " + probe.message());
        }

        int nodeCount = closedRoute ? pointCount : pointCount + 1;
        int endDepot = closedRoute ? depotIndex : pointCount;
        long[][] costs = expandMatrix(matrixMeters, pointCount, closedRoute);

        RoutingModel routing = null;
        try {
            Loader.loadNativeLibraries();
            // 起点与终点不同（开放路线的虚拟终点）必须走 starts/ends 数组构造器
            RoutingIndexManager manager = new RoutingIndexManager(
                    nodeCount, 1, new int[]{depotIndex}, new int[]{endDepot});
            routing = new RoutingModel(manager);

            final int transitIndex = routing.registerTransitCallback((long fromIndex, long toIndex) ->
                    costs[manager.indexToNode(fromIndex)][manager.indexToNode(toIndex)]);
            routing.setArcCostEvaluatorOfAllVehicles(transitIndex);

            int timeLimit = normalizeTimeLimit(timeLimitMs);
            Duration limit = Duration.newBuilder()
                    .setSeconds(timeLimit / 1000L)
                    .setNanos((int) ((timeLimit % 1000L) * 1_000_000L))
                    .build();
            RoutingSearchParameters parameters = main.defaultRoutingSearchParameters()
                    .toBuilder()
                    .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PATH_CHEAPEST_ARC)
                    .setLocalSearchMetaheuristic(LocalSearchMetaheuristic.Value.GUIDED_LOCAL_SEARCH)
                    .setTimeLimit(limit)
                    .build();

            var assignment = routing.solveWithParameters(parameters);
            if (assignment == null) {
                return RouteSolution.failed("OR-Tools 未求出可行解");
            }

            List<Integer> visitOrder = new ArrayList<>();
            long index = routing.start(0);
            while (!routing.isEnd(index)) {
                visitOrder.add(manager.indexToNode(index));
                index = assignment.value(routing.nextVar(index));
            }
            visitOrder.add(manager.indexToNode(index));
            // 开放路线的末位是虚拟终点，不属于真实停靠点
            if (!closedRoute && !visitOrder.isEmpty()
                    && visitOrder.get(visitOrder.size() - 1) == pointCount) {
                visitOrder.remove(visitOrder.size() - 1);
            }
            long totalMeters = Math.round(assignment.objectiveValue());
            return new RouteSolution(visitOrder, totalMeters, true,
                    "status=" + routing.status() + ", points=" + pointCount);
        } catch (Throwable t) {
            log.warn("[末端TSP] OR-Tools 求解失败（调用方需降级本地贪心）: points={}, err={}",
                    pointCount, t.toString());
            return RouteSolution.failed(t.getClass().getSimpleName() + ": " + safeMessage(t));
        } finally {
            if (routing != null) {
                try {
                    routing.delete();
                } catch (Throwable ignored) {
                    // native handle 释放失败不影响结论
                }
            }
        }
    }

    /**
     * 开放路线：追加一个「虚拟终点」节点，只进不出，入弧成本 0。
     */
    private long[][] expandMatrix(long[][] matrix, int pointCount, boolean closedRoute) {
        if (closedRoute) {
            return matrix;
        }
        long[][] expanded = new long[pointCount + 1][pointCount + 1];
        for (int i = 0; i < pointCount; i++) {
            System.arraycopy(matrix[i], 0, expanded[i], 0, pointCount);
            // 真实点 → 虚拟终点：0（结束不额外计费）
            expanded[i][pointCount] = 0L;
        }
        // 虚拟终点 → 任何点：保持 0（该节点不会被再次访问，仅作 end depot）
        return expanded;
    }

    private int normalizeTimeLimit(Integer timeLimitMs) {
        if (timeLimitMs == null || timeLimitMs <= 0) {
            return DEFAULT_TIME_LIMIT_MS;
        }
        return Math.min(timeLimitMs, MAX_TIME_LIMIT_MS);
    }

    private static String safeMessage(Throwable t) {
        String message = t.getMessage();
        if (message == null) {
            return "solve failed";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }
}
