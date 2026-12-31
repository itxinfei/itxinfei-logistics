package com.itxinfei.logistics.optimizer.application;

import com.itxinfei.logistics.optimizer.api.dto.SolveTerminalRouteRequest;
import com.itxinfei.logistics.optimizer.api.dto.TerminalRouteSolveResponse;
import com.itxinfei.logistics.optimizer.domain.OptimizerRequestException;
import com.itxinfei.logistics.optimizer.engine.ortools.OrToolsTerminalRouteEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * 末端路径（TSP）求解应用服务（《109》§SPEC-3）。
 *
 * <p>职责：入参校验 → 调 OR-Tools 引擎 → 组装响应。引擎不可用/无解不抛异常，
 * 返回 {@code status=FAILED}，由 dispatch 降级到本地贪心最近邻（绝不让排线失败）。</p>
 *
 * <p>{@code @Service} 不可省：{@code LoadPlanController} 构造注入本类，缺注解时
 * 「No qualifying bean」会让整个 optimizer 启动失败（2026-12-31 实测）。</p>
 */
@Service
public class TerminalRouteApplicationService {

    private static final Logger log = LoggerFactory.getLogger(TerminalRouteApplicationService.class);

    private final OrToolsTerminalRouteEngine engine;

    public TerminalRouteApplicationService(OrToolsTerminalRouteEngine engine) {
        this.engine = engine;
    }

    public TerminalRouteSolveResponse solve(SolveTerminalRouteRequest request) {
        long startNanos = System.nanoTime();
        String requestId = UUID.randomUUID().toString();
        int depotIndex = request.depotIndex() == null ? 0 : request.depotIndex();

        validate(request, depotIndex);

        boolean closedRoute = Boolean.TRUE.equals(request.closedRoute());
        OrToolsTerminalRouteEngine.RouteSolution solution = engine.solve(
                request.pointIds().size(), request.matrixMeters(), depotIndex, closedRoute,
                request.timeLimitMs());
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;

        if (!solution.feasible()) {
            log.warn("[末端TSP] 求解未成功，调用方需降级: requestId={}, message={}", requestId, solution.message());
            return new TerminalRouteSolveResponse(requestId, request.tenantId(), List.of(), 0L,
                    "OR_TOOLS", TerminalRouteSolveResponse.STATUS_FAILED, solution.message(),
                    null, durationMs);
        }
        log.info("[末端TSP] 求解完成: requestId={}, points={}, totalMeters={}, durationMs={}",
                requestId, request.pointIds().size(), solution.totalMeters(), durationMs);
        return new TerminalRouteSolveResponse(requestId, request.tenantId(), solution.visitOrder(),
                solution.totalMeters(), "OR_TOOLS", TerminalRouteSolveResponse.STATUS_SOLVED,
                solution.message(), TerminalRouteSolveResponse.ALGORITHM_OR_TOOLS, durationMs);
    }

    /**
     * 入参校验：点数、矩阵维度与取值。任一不满足抛 400 语义的 {@link OptimizerRequestException}。
     */
    private void validate(SolveTerminalRouteRequest request, int depotIndex) {
        int pointCount = request.pointIds().size();
        if (pointCount < 2) {
            throw new OptimizerRequestException("末端路线至少需要 2 个停靠点");
        }
        if (pointCount > OrToolsTerminalRouteEngine.MAX_POINTS) {
            throw new OptimizerRequestException("末端路线最多支持 " + OrToolsTerminalRouteEngine.MAX_POINTS + " 个停靠点");
        }
        if (depotIndex < 0 || depotIndex >= pointCount) {
            throw new OptimizerRequestException("起点下标越界: " + depotIndex);
        }
        long[][] matrix = request.matrixMeters();
        if (matrix.length != pointCount) {
            throw new OptimizerRequestException("距离矩阵行数(" + matrix.length + ")与点数(" + pointCount + ")不一致");
        }
        for (int i = 0; i < matrix.length; i++) {
            if (matrix[i] == null || matrix[i].length != pointCount) {
                throw new OptimizerRequestException("距离矩阵第 " + i + " 行列数与点数不一致");
            }
            for (int j = 0; j < matrix[i].length; j++) {
                if (matrix[i][j] < 0) {
                    throw new OptimizerRequestException("距离矩阵存在负值: [" + i + "][" + j + "]");
                }
            }
        }
    }
}
