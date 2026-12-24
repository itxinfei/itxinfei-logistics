package com.itxinfei.logistics.optimizer.engine.ortools;

import com.google.ortools.Loader;
import com.google.ortools.linearsolver.MPConstraint;
import com.google.ortools.linearsolver.MPObjective;
import com.google.ortools.linearsolver.MPSolver;
import com.google.ortools.linearsolver.MPVariable;
import com.itxinfei.logistics.common.loadplan.constant.CategoryRule;
import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.optimizer.api.dto.ConstraintViolationDto;
import com.itxinfei.logistics.optimizer.api.dto.LoadPlanSolveResponse;
import com.itxinfei.logistics.optimizer.api.dto.SolveLoadPlanRequest;
import com.itxinfei.logistics.optimizer.config.OptimizerProperties;
import com.itxinfei.logistics.optimizer.domain.EngineName;
import com.itxinfei.logistics.optimizer.engine.BinAssignment;
import com.itxinfei.logistics.optimizer.engine.LoadPlanEngine;
import com.itxinfei.logistics.optimizer.engine.LoadPlanResponseAssembler;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadOrder;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadProblem;
import com.itxinfei.logistics.optimizer.engine.PreparedVehicle;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OR-Tools MIP/SCIP 容量配载引擎。
 * 模型：x[o,v] 表示订单是否入车，y[v] 表示车辆是否启用，最小化启用车辆数和固定成本。
 */
@Component
public class OrToolsLoadPlanEngine implements LoadPlanEngine {

    private static final int WEIGHT_SCALE = 1_000;       // kg -> g
    private static final int VOLUME_SCALE = 1_000_000;  // m3 -> cm3
    /** 单次求解时间上限（毫秒）：防止调用方传入超大值把请求线程钉死。 */
    private static final int MAX_TIME_LIMIT_MS = 120_000;

    private final OptimizerProperties properties;
    private final OrToolsRuntimeProbe runtimeProbe;
    private final LoadPlanResponseAssembler assembler;

    public OrToolsLoadPlanEngine(OptimizerProperties properties,
                                 OrToolsRuntimeProbe runtimeProbe,
                                 LoadPlanResponseAssembler assembler) {
        this.properties = properties;
        this.runtimeProbe = runtimeProbe;
        this.assembler = assembler;
    }

    @Override
    public EngineName engine() {
        return EngineName.OR_TOOLS;
    }

    @Override
    public boolean enabled() {
        return runtimeProbe.isEnabled();
    }

    @Override
    public boolean available() {
        return runtimeProbe.isEnabled() && runtimeProbe.probe().available();
    }

    @Override
    public LoadPlanSolveResponse solve(SolveLoadPlanRequest request, PreparedLoadProblem problem, long startNanos) {
        OrToolsRuntimeProbe.ProbeResult probe = runtimeProbe.probe();
        if (!probe.available()) {
            throw new OrToolsSolveException("OR-Tools 不可用: " + probe.status() + " - " + probe.message());
        }

        List<PreparedVehicle> eligibleVehicles = problem.vehicles().stream()
                .filter(PreparedVehicle::eligible)
                .toList();
        if (eligibleVehicles.isEmpty()) {
            return assembler.infeasible(request, EngineName.OR_TOOLS, EngineName.OR_TOOLS,
                    List.of(), problem.violations(), List.of(), startNanos, properties);
        }

        MPSolver solver = null;
        try {
            Loader.loadNativeLibraries();
            solver = MPSolver.createSolver("SCIP");
            if (solver == null) {
                throw new OrToolsSolveException("OR-Tools SCIP backend 创建失败");
            }
            // 上限保护：调用方传入超大 timeLimitMs 会把请求线程钉死，统一夹到 MAX_TIME_LIMIT_MS
            int configuredTimeLimit = request.timeLimitMs() != null
                    ? request.timeLimitMs()
                    : properties.previewTimeLimitMs();
            int timeLimitMs = Math.min(configuredTimeLimit, MAX_TIME_LIMIT_MS);
            solver.setTimeLimit(timeLimitMs);

            // --- 读取 OR-Tools 目标函数配置 ---
            OptimizerProperties.OrTools orToolsCfg = properties.engines().ortools();
            OptimizerProperties.Objective objCfg = orToolsCfg.objective();
            boolean softAssignment = Boolean.TRUE.equals(objCfg.softOrderAssignment());
            double newTruckCost = objCfg.enabledNewTruckCost();
            double fixedCostMult = objCfg.fixedCostMultiplier();
            double dummyPenalty = objCfg.dummyPenalty();

            // --- 变量矩阵：assignment[order][vehicle_or_dummy] ---
            int orderCount = problem.orders().size();
            int vehicleCount = eligibleVehicles.size();
            int totalCols = softAssignment ? vehicleCount + 1 : vehicleCount; // +1 虚拟车列
            MPVariable[][] assignment = new MPVariable[orderCount][totalCols];
            MPVariable[] vehicleUsed = new MPVariable[vehicleCount];
            // 虚拟车也需要一个 binary var（软约束开关），罚分在目标函数里体现
            MPVariable dummyUsed = softAssignment ? solver.makeIntVar(0, orderCount, "dummy_orders") : null;

            for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                vehicleUsed[vehicleIndex] = solver.makeIntVar(0, 1, "vehicle_used_" + vehicleIndex);
            }
            for (int orderIndex = 0; orderIndex < orderCount; orderIndex++) {
                for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                    assignment[orderIndex][vehicleIndex] = solver.makeIntVar(0, 1,
                            "order_" + orderIndex + "_vehicle_" + vehicleIndex);
                }
                if (softAssignment) {
                    assignment[orderIndex][vehicleCount] = solver.makeIntVar(0, 1,
                            "order_" + orderIndex + "_dummy");
                }
            }

            // --- 约束 ---
            for (int orderIndex = 0; orderIndex < orderCount; orderIndex++) {
                // 硬约束 [1,1]：每票必须分配到某处（软约束下包括虚拟车）
                MPConstraint exactlyOneVehicle = solver.makeConstraint(1, 1, "one_vehicle_order_" + orderIndex);
                for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                    // P2-⑤ 货物类别硬约束：类别不允许的 (o, v) 对，不加 coefficient → solver 只能选允许的车
                    if (!CategoryRule.isAllowed(
                            eligibleVehicles.get(vehicleIndex).allowedCategories(),
                            problem.orders().get(orderIndex).categoryCode())) {
                        continue;
                    }
                    exactlyOneVehicle.setCoefficient(assignment[orderIndex][vehicleIndex], 1);
                }
                if (softAssignment) {
                    exactlyOneVehicle.setCoefficient(assignment[orderIndex][vehicleCount], 1);
                }
            }
            if (softAssignment) {
                // dummyUsed = sum(assignment[*][dummy])，供目标函数直接用 dummyPenalty
                MPConstraint dummySum = solver.makeConstraint(0, 0, "dummy_sum");
                dummySum.setCoefficient(dummyUsed, -1);
                for (int orderIndex = 0; orderIndex < orderCount; orderIndex++) {
                    dummySum.setCoefficient(assignment[orderIndex][vehicleCount], 1);
                }
            }

            for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                PreparedVehicle vehicle = eligibleVehicles.get(vehicleIndex);
                MPConstraint weightCapacity = solver.makeConstraint(0, Double.POSITIVE_INFINITY,
                        "weight_capacity_" + vehicleIndex);
                MPConstraint volumeCapacity = solver.makeConstraint(0, Double.POSITIVE_INFINITY,
                        "volume_capacity_" + vehicleIndex);
                weightCapacity.setCoefficient(vehicleUsed[vehicleIndex],
                        vehicle.effectiveWeightKg() * WEIGHT_SCALE);
                volumeCapacity.setCoefficient(vehicleUsed[vehicleIndex],
                        vehicle.effectiveVolumeM3() * VOLUME_SCALE);
                for (int orderIndex = 0; orderIndex < orderCount; orderIndex++) {
                    PreparedLoadOrder order = problem.orders().get(orderIndex);
                    // P2-⑤ 类别不允许的 (o, v) 对不加容量 coefficient
                    if (!CategoryRule.isAllowed(vehicle.allowedCategories(), order.categoryCode())) {
                        continue;
                    }
                    weightCapacity.setCoefficient(assignment[orderIndex][vehicleIndex],
                            -order.weightKg() * WEIGHT_SCALE);
                    volumeCapacity.setCoefficient(assignment[orderIndex][vehicleIndex],
                            -order.volumeM3() * VOLUME_SCALE);
                }
            }

            // --- 时间窗软约束（P2-⑧：三字段齐自动启用 maxArrival，缺失则用 softBuffer 补算） ---
            OptimizerProperties.TimeWindow twCfg = orToolsCfg.timeWindow();
            boolean timeWindowEnabled = true;
            for (PreparedVehicle v : eligibleVehicles) {
                // departureTimeMinutes + estimatedTravelMinutes 必须有
                if (v.departureTimeMinutes() == null || v.estimatedTravelMinutes() == null) {
                    timeWindowEnabled = false;
                    break;
                }
                // maxArrivalMinutes 可显式提供也可 softBuffer 自动补算，但前两字段齐了就够
            }
            // 预先计算每辆车的 effective maxArrival（显式优先，softBuffer 兜底）
            long[] effectiveMaxArrival = null;
            if (timeWindowEnabled) {
                effectiveMaxArrival = new long[vehicleCount];
                int softBuffer = twCfg.softBufferMinutes() != null ? twCfg.softBufferMinutes() : 60;
                for (int i = 0; i < vehicleCount; i++) {
                    PreparedVehicle v = eligibleVehicles.get(i);
                    if (v.maxArrivalMinutes() != null) {
                        effectiveMaxArrival[i] = v.maxArrivalMinutes();
                    } else {
                        effectiveMaxArrival[i] = v.departureTimeMinutes()
                                + v.estimatedTravelMinutes()
                                + softBuffer;
                    }
                }
            }
            MPVariable[] lateSlack = null;
            // 只实现软时间窗（softArrival=true）；hard 配置在入口即显式拒绝，绝不静默放行。
            if (timeWindowEnabled && Boolean.TRUE.equals(twCfg.softArrival())) {
                lateSlack = new MPVariable[vehicleCount];
                for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                    PreparedVehicle vehicle = eligibleVehicles.get(vehicleIndex);
                    // 硬约束 1：arrival[v] = departure[v] + travel[v] + lateSlack[v]
                    // 这里不建 arrival 变量，直接让 lateSlack[v] ≥ departure[v] + travel[v] - maxArrival[v]
                    // 简化 MIP：lateSlack[v] 代表迟到分钟数，arrival = departure + travel 假设同路同耗时
                    long departurePlusTravel = vehicle.departureTimeMinutes()
                            + vehicle.estimatedTravelMinutes();
                    long maxArrival = effectiveMaxArrival[vehicleIndex];
                    lateSlack[vehicleIndex] = solver.makeIntVar(0,
                            Math.max(0L, departurePlusTravel - maxArrival) + 1440L,
                            "late_slack_" + vehicleIndex);
                    // 硬约束 2：lateSlack[v] ≥ arrival[v] - maxArrival[v]（迟到不小于实际超时）
                    // big-M 松弛：lateSlack[v] ≥ minLate - M*(1 - vehicleUsed[v])
                    //   → vehicleUsed[v]=1: lateSlack[v] ≥ minLate
                    //   → vehicleUsed[v]=0: lateSlack[v] ≥ minLate - M（松弛成非绑定）
                    long minLate = departurePlusTravel - maxArrival; // 可为负
                    long bigM = Math.max(1440L, Math.max(0L, minLate));
                    MPConstraint lateCons = solver.makeConstraint(
                            Math.min(0L, minLate - bigM), Long.MAX_VALUE, "late_" + vehicleIndex);
                    lateCons.setCoefficient(lateSlack[vehicleIndex], 1);
                    lateCons.setCoefficient(vehicleUsed[vehicleIndex], -bigM);
                    // 硬约束 3（上界）：lateSlack[v] ≤ bigM * vehicleUsed[v]
                    // 确保未启用车辆的 lateSlack 强制为 0，不浪费目标函数值
                    MPConstraint lateUpper = solver.makeConstraint(Long.MIN_VALUE, 0L, "late_upper_" + vehicleIndex);
                    lateUpper.setCoefficient(lateSlack[vehicleIndex], 1);
                    lateUpper.setCoefficient(vehicleUsed[vehicleIndex], -bigM);
                }
            }

            // --- 目标函数：配置化 ---
            MPObjective objective = solver.objective();
            for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                PreparedVehicle vehicle = eligibleVehicles.get(vehicleIndex);
                double coefficient = newTruckCost + vehicle.fixedCost() * fixedCostMult;
                objective.setCoefficient(vehicleUsed[vehicleIndex], coefficient);
                // 迟到罚分（每分钟 latePenalty）
                if (timeWindowEnabled && lateSlack != null && lateSlack[vehicleIndex] != null) {
                    objective.setCoefficient(lateSlack[vehicleIndex], twCfg.latePenaltyPerMinute());
                }
            }
            if (softAssignment && dummyUsed != null) {
                objective.setCoefficient(dummyUsed, dummyPenalty);
            }
            objective.setMinimization();

            MPSolver.ResultStatus resultStatus = solver.solve();
            if (resultStatus != MPSolver.ResultStatus.OPTIMAL
                    && resultStatus != MPSolver.ResultStatus.FEASIBLE) {
                List<ConstraintViolationDto> violations = new ArrayList<>(problem.violations());
                violations.add(ConstraintViolationDto.hard(
                        "ORTOOLS_NO_FEASIBLE_SOLUTION",
                        "OR-Tools 未找到满足硬约束的方案，status=" + resultStatus));
                return assembler.infeasible(request, EngineName.OR_TOOLS, EngineName.OR_TOOLS,
                        List.of(), violations, List.of(), startNanos, properties);
            }

            Map<String, BinAssignment> assignmentByVehicleId = new HashMap<>();
            List<BinAssignment> bins = new ArrayList<>();
            for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                if (vehicleUsed[vehicleIndex].solutionValue() >= 0.5d) {
                    BinAssignment bin = new BinAssignment(eligibleVehicles.get(vehicleIndex));
                    bins.add(bin);
                    assignmentByVehicleId.put(eligibleVehicles.get(vehicleIndex).vehicleId(), bin);
                }
            }

            List<ConstraintViolationDto> violations = new ArrayList<>(problem.violations());
            List<String> unassignedOrderIds = new ArrayList<>();

            for (int orderIndex = 0; orderIndex < orderCount; orderIndex++) {
                PreparedLoadOrder order = problem.orders().get(orderIndex);
                boolean assigned = false;
                for (int vehicleIndex = 0; vehicleIndex < vehicleCount; vehicleIndex++) {
                    if (assignment[orderIndex][vehicleIndex].solutionValue() >= 0.5d) {
                        BinAssignment bin = assignmentByVehicleId.get(eligibleVehicles.get(vehicleIndex).vehicleId());
                        if (bin == null) {
                            throw new OrToolsSolveException("OR-Tools 返回订单分配到了未启用车辆");
                        }
                        bin.add(order);
                        assigned = true;
                    }
                }
                if (!assigned) {
                    if (softAssignment) {
                        // 软约束下：订单被分配到虚拟车列 → 运力不足，转人工
                        unassignedOrderIds.add(order.orderId());
                    } else {
                        throw new OrToolsSolveException("OR-Tools 返回结果中订单未分配车辆: " + order.orderId());
                    }
                }
            }

            if (!unassignedOrderIds.isEmpty()) {
                violations.add(ConstraintViolationDto.hard(
                        "ORTOOLS_DUMMY_ASSIGNMENT",
                        "OR-Tools 软约束下 " + unassignedOrderIds.size()
                                + " 单因候选运力不足未分配: " + unassignedOrderIds));
            }

            bins.sort((left, right) -> Integer.compare(
                    eligibleVehicles.indexOf(left.vehicle()),
                    eligibleVehicles.indexOf(right.vehicle())));
            List<String> metadata = new ArrayList<>();
            metadata.add("OR-Tools status=" + resultStatus + ", wallTime=" + solver.wallTime() + "ms");
            metadata.add("softAssignment=" + softAssignment + ", newTruckCost=" + newTruckCost
                    + ", fixedCostMult=" + fixedCostMult + ", dummyPenalty=" + dummyPenalty);
            metadata.add("timeWindowEnabled=" + timeWindowEnabled
                    + (timeWindowEnabled ? ", latePenalty/min=" + twCfg.latePenaltyPerMinute() : ""));
            if (timeWindowEnabled && lateSlack != null) {
                int lateCount = 0;
                int totalLateMinutes = 0;
                for (int i = 0; i < vehicleCount; i++) {
                    if (vehicleUsed[i].solutionValue() >= 0.5d && lateSlack[i] != null) {
                        int minutes = (int) Math.round(lateSlack[i].solutionValue());
                        if (minutes > 0) {
                            lateCount++;
                            totalLateMinutes += minutes;
                        }
                    }
                }
                metadata.add("lateVehicles=" + lateCount + ", totalLateMinutes=" + totalLateMinutes);
            }
            metadata.add("unassignedOrders=" + unassignedOrderIds.size());
            return assembler.feasible(request, EngineName.OR_TOOLS, EngineName.OR_TOOLS,
                    bins, violations, metadata, startNanos, properties);
        } catch (OrToolsSolveException e) {
            throw e;
        } catch (Throwable t) {
            throw new OrToolsSolveException("OR-Tools 求解失败: " + t.getClass().getSimpleName(), t);
        } finally {
            if (solver != null) {
                solver.delete();
            }
        }
    }
}
