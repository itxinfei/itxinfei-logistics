package com.itxinfei.logistics.optimizer.application;

import com.itxinfei.logistics.optimizer.api.dto.EngineInfoDto;
import com.itxinfei.logistics.optimizer.api.dto.EnginesResponse;
import com.itxinfei.logistics.optimizer.api.dto.LoadPlanSolveResponse;
import com.itxinfei.logistics.optimizer.api.dto.SolveLoadPlanRequest;
import com.itxinfei.logistics.optimizer.config.OptimizerProperties;
import com.itxinfei.logistics.optimizer.domain.EngineName;
import com.itxinfei.logistics.optimizer.domain.OptimizerUnavailableException;
import com.itxinfei.logistics.optimizer.domain.OptimizerUnsupportedException;
import com.itxinfei.logistics.optimizer.engine.LoadPlanPreparator;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadProblem;
import com.itxinfei.logistics.optimizer.engine.ortools.OrToolsLoadPlanEngine;
import com.itxinfei.logistics.optimizer.engine.ortools.OrToolsRuntimeProbe;
import com.itxinfei.logistics.optimizer.engine.rule.RuleLoadPlanEngine;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 求解应用服务：选择引擎、执行容量配载、处理降级和规则对照。
 */
@Service
public class LoadPlanApplicationService {

    private final OptimizerProperties properties;
    private final LoadPlanPreparator preparator;
    private final RuleLoadPlanEngine ruleEngine;
    private final OrToolsLoadPlanEngine orToolsEngine;
    private final OrToolsRuntimeProbe orToolsProbe;

    public LoadPlanApplicationService(OptimizerProperties properties,
                                      LoadPlanPreparator preparator,
                                      RuleLoadPlanEngine ruleEngine,
                                      OrToolsLoadPlanEngine orToolsEngine,
                                      OrToolsRuntimeProbe orToolsProbe) {
        this.properties = properties;
        this.preparator = preparator;
        this.ruleEngine = ruleEngine;
        this.orToolsEngine = orToolsEngine;
        this.orToolsProbe = orToolsProbe;
    }

    public LoadPlanSolveResponse solveLoadPlan(SolveLoadPlanRequest request) {
        long startNanos = System.nanoTime();
        EngineName requested = request.engine() == null ? properties.defaultEngine() : request.engine();
        PreparedLoadProblem problem = preparator.prepare(request);

        if (requested == EngineName.TIMEFOLD) {
            throw new OptimizerUnsupportedException("Timefold 排班/波次能力属于 P2，当前服务尚未启用");
        }
        if (requested == EngineName.OR_TOOLS) {
            rejectHardTimeWindow(request);
            return solveWithOrTools(request, problem, startNanos, requested);
        }
        return ruleEngine.solve(request, problem, startNanos);
    }

    /**
     * 硬时间窗（softArrival=false）显式拒绝。
     *
     * <p>引擎只实现软约束（迟到罚分）；原实现在 hard 配置下静默跳过整段约束，
     * 求解器照常产出迟到方案，配置语义与实现不符。这里在入口直接拒绝，
     * 避免「以为设了硬窗、实际没生效」的隐性降级。</p>
     */
    private void rejectHardTimeWindow(SolveLoadPlanRequest request) {
        OptimizerProperties.TimeWindow timeWindow = properties.engines().ortools().timeWindow();
        if (timeWindow == null || !Boolean.FALSE.equals(timeWindow.softArrival())) {
            return;
        }
        boolean hasTimeWindowData = request.vehicles().stream()
                .anyMatch(v -> v.departureTimeMinutes() != null && v.estimatedTravelMinutes() != null);
        if (hasTimeWindowData) {
            throw new OptimizerUnsupportedException(
                    "硬时间窗（softArrival=false）暂未实现，请改用软约束（softArrival=true）或调整候选车辆");
        }
    }

    private LoadPlanSolveResponse solveWithOrTools(SolveLoadPlanRequest request,
                                                   PreparedLoadProblem problem,
                                                   long startNanos,
                                                   EngineName requested) {
        OrToolsRuntimeProbe.ProbeResult probe = orToolsProbe.probe();
        boolean fallbackAllowed = !Boolean.FALSE.equals(request.fallbackAllowed());
        if (!probe.available()) {
            if (fallbackAllowed) {
                LoadPlanSolveResponse response = ruleEngine.solve(request, problem, startNanos);
                return withFallbackWarning(response, requested, "OR_TOOLS_UNAVAILABLE_FALLBACK_RULE",
                        "OR-Tools 不可用，已降级规则引擎: " + probe.status() + " - " + probe.message());
            }
            throw new OptimizerUnavailableException("OR-Tools 不可用且请求禁止降级: " + probe.message());
        }

        try {
            LoadPlanSolveResponse response = orToolsEngine.solve(request, problem, startNanos);
            if (Boolean.TRUE.equals(request.compareRule()) || Boolean.TRUE.equals(properties.compareRule())) {
                LoadPlanSolveResponse ruleResponse = ruleEngine.solve(request, problem, startNanos);
                List<String> warnings = new ArrayList<>(response.warnings());
                if (response.feasible() && ruleResponse.feasible()
                        && ruleResponse.usedVehicleCount() < response.usedVehicleCount()) {
                    warnings.add("RULE_COMPARE_USED_VEHICLES_LESS: rule="
                            + ruleResponse.usedVehicleCount() + ", ortools=" + response.usedVehicleCount());
                } else {
                    warnings.add("RULE_COMPARE_DONE: ruleUsedVehicles="
                            + ruleResponse.usedVehicleCount() + ", ortoolsUsedVehicles="
                            + response.usedVehicleCount());
                }
                return withWarnings(response, warnings);
            }
            return response;
        } catch (RuntimeException e) {
            if (!fallbackAllowed) {
                throw new OptimizerUnavailableException("OR-Tools 求解失败且请求禁止降级: " + e.getMessage());
            }
            LoadPlanSolveResponse response = ruleEngine.solve(request, problem, startNanos);
            return withFallbackWarning(response, requested, "ORTOOLS_SOLVE_FAILED_FALLBACK_RULE",
                    "OR-Tools 求解失败，已降级规则引擎: " + e.getClass().getSimpleName());
        }
    }

    public EnginesResponse engines() {
        return new EnginesResponse(properties.defaultEngine(), List.of(
                new EngineInfoDto(
                        EngineName.RULE,
                        "确定性规则引擎",
                        "built-in",
                        "proprietary",
                        true,
                        true,
                        "AVAILABLE",
                        List.of("LOAD_PLAN", "BEST_FIT_DECREASING", "HARD_CAPACITY", "DETERMINISTIC_FALLBACK"),
                        "规则引擎内置可用",
                        null),
                orToolsInfo(),
                new EngineInfoDto(
                        EngineName.TIMEFOLD,
                        "Timefold Community 排班/波次引擎",
                        properties.engines().timefold().version(),
                        "Apache-2.0",
                        Boolean.TRUE.equals(properties.engines().timefold().enabled()),
                        false,
                        "NOT_BUNDLED",
                        List.of("SCHEDULE", "PLANNED_P2"),
                        "P2 阶段再评估并引入社区版，当前服务不打包 Timefold",
                        null)
        ));
    }

    private EngineInfoDto orToolsInfo() {
        OrToolsRuntimeProbe.ProbeResult probe = orToolsProbe.probe();
        return new EngineInfoDto(
                EngineName.OR_TOOLS,
                "Google OR-Tools MIP/SCIP",
                probe.version(),
                "Apache-2.0",
                orToolsProbe.isEnabled(),
                probe.available(),
                probe.status().name(),
                List.of("LOAD_PLAN", "BIN_PACKING", "MULTI_VEHICLE_SPLIT", "CVRP_PLANNED"),
                probe.message(),
                probe.checkedAt()
        );
    }

    private LoadPlanSolveResponse withFallbackWarning(LoadPlanSolveResponse response,
                                                       EngineName requestedEngine,
                                                       String code, String message) {
        List<String> warnings = new ArrayList<>(response.warnings());
        warnings.add(code + ": " + message);
        // fallback 到其他引擎时，requestedEngine 保持用户请求的值（OR_TOOLS），
        // engineUsed 才是实际执行的引擎（RULE），让调用方能看到完整链路
        LoadPlanSolveResponse base = withWarnings(response, warnings);
        return new LoadPlanSolveResponse(
                base.requestId(), base.requestHash(), base.tenantId(), base.sceneCode(),
                requestedEngine, base.engineUsed(), base.status(), base.feasible(),
                base.resultCode(), base.message(), base.orderCount(), base.vehicleCount(),
                base.usedVehicleCount(), base.totalPieceCount(), base.totalWeightKg(),
                base.totalVolumeM3(), base.overallWeightUtilization(),
                base.overallVolumeUtilization(), base.solveDurationMs(), base.bins(),
                base.violations(), List.copyOf(warnings), base.score());
    }

    private LoadPlanSolveResponse withWarnings(LoadPlanSolveResponse response, List<String> warnings) {
        return new LoadPlanSolveResponse(
                response.requestId(),
                response.requestHash(),
                response.tenantId(),
                response.sceneCode(),
                response.requestedEngine(),
                response.engineUsed(),
                response.status(),
                response.feasible(),
                response.resultCode(),
                response.message(),
                response.orderCount(),
                response.vehicleCount(),
                response.usedVehicleCount(),
                response.totalPieceCount(),
                response.totalWeightKg(),
                response.totalVolumeM3(),
                response.overallWeightUtilization(),
                response.overallVolumeUtilization(),
                response.solveDurationMs(),
                response.bins(),
                response.violations(),
                List.copyOf(warnings),
                response.score()
        );
    }
}
