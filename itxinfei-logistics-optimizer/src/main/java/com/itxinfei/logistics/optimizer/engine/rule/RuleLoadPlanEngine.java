package com.itxinfei.logistics.optimizer.engine.rule;

import com.itxinfei.logistics.common.loadplan.model.LoadPlanResult;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.optimizer.api.dto.ConstraintViolationDto;
import com.itxinfei.logistics.optimizer.api.dto.LoadPlanSolveResponse;
import com.itxinfei.logistics.optimizer.api.dto.SolveLoadPlanRequest;
import com.itxinfei.logistics.optimizer.config.OptimizerProperties;
import com.itxinfei.logistics.optimizer.domain.EngineName;
import com.itxinfei.logistics.optimizer.engine.BinAssignment;
import com.itxinfei.logistics.optimizer.engine.LoadPlanResponseAssembler;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadOrder;
import com.itxinfei.logistics.optimizer.engine.PreparedLoadProblem;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 确定性 Best Fit Decreasing 规则引擎。
 *
 * <p>实现策略：委托 common 模块的 {@link com.itxinfei.logistics.common.loadplan.engine.LoadPlanEngine}
 * 做 BFD + 空车合并后处理。本引擎只做模型转换（optimizer ↔ common）和结果组装。
 * 这样 common 引擎的所有约束（资格检查、排序链、BFD 选箱、空车合并）在此处完全复用，
 * optimizer Rule 引擎不再维护独立的 BFD 实现。</p>
 *
 * @since 2026-12-13 委托 common 引擎落地
 */
@Component
public class RuleLoadPlanEngine implements com.itxinfei.logistics.optimizer.engine.LoadPlanEngine {

    private final OptimizerProperties properties;
    private final LoadPlanResponseAssembler assembler;
    private final com.itxinfei.logistics.common.loadplan.engine.LoadPlanEngine commonEngine;

    public RuleLoadPlanEngine(OptimizerProperties properties, LoadPlanResponseAssembler assembler) {
        this.properties = properties;
        this.assembler = assembler;
        this.commonEngine = new com.itxinfei.logistics.common.loadplan.engine.LoadPlanEngine(); // common 引擎是纯 POJO，直接 new
    }

    @Override
    public EngineName engine() {
        return EngineName.RULE;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public LoadPlanSolveResponse solve(SolveLoadPlanRequest request, PreparedLoadProblem problem, long startNanos) {
        LocalDateTime now = LocalDateTime.now();

        // optimizer LoadPlanPreparator 在 prepare 阶段已完成资格过滤（eligible=true 才进 vehicles()）
        // converter 把资格字段硬设为"通过状态"，common 引擎的 checkVehicleEligibility 会全部通过
        List<PreparedLoadOrder> allOrders = problem.orders();
        if (allOrders.isEmpty() || problem.vehicles().isEmpty()) {
            List<ConstraintViolationDto> violations = new ArrayList<>(problem.violations());
            violations.add(ConstraintViolationDto.hard(
                    "NO_ELIGIBLE_INPUT",
                    "规则引擎输入订单或候选车辆为空，无法求解",
                    null, null, null, null));
            return assembler.infeasible(request, EngineName.RULE, EngineName.RULE,
                    List.of(), violations, List.of(), startNanos, properties);
        }

        LoadPlanRuleConfig commonConfig = OptimizerModelConverter.toCommonConfig(properties);
        LoadPlanResult commonResult = commonEngine.solve(
                OptimizerModelConverter.toCommonCargoItems(allOrders, now),
                OptimizerModelConverter.toCommonVehicles(problem.vehicles(), now, commonConfig),
                commonConfig,
                now);

        // common → optimizer 转换
        OptimizerModelConverter.ConvertedResult converted =
                OptimizerModelConverter.fromCommonResult(commonResult, problem, allOrders);

        List<BinAssignment> bins = converted.bins();
        // Preparator 侧的 violations（输入前置诊断） + common 引擎的 issues（求解中）
        // 注意：Preparator 的 violations 是启发式前置检查，可能在 common 引擎实际求解时"虚警"（例如
        // Preparator 用 maxVehicle 估算单票容量上限而 common 引擎实际装上了），所以这里以 common
        // 引擎的 feasible 为最终判断——feasible=true 时把 violations 当作 warnings 传递，不阻塞 feasible。
        List<ConstraintViolationDto> violations = new ArrayList<>(problem.violations());
        violations.addAll(converted.violations());

        List<String> metadata = new ArrayList<>();
        metadata.add("Rule delegated to common LoadPlanEngine v1, feasible=" + converted.feasible()
                + ", unassigned=" + converted.unassignedCount()
                + ", prepViolations=" + problem.violations().size()
                + ", commonIssues=" + converted.violations().size());

        if (!converted.feasible()) {
            List<String> warnings = new ArrayList<>();
            warnings.add("规则引擎（委托 common）检测到容量硬约束风险，未分配订单必须转人工处理");
            warnings.addAll(metadata);
            return assembler.infeasible(request, EngineName.RULE, EngineName.RULE,
                    bins, violations, warnings, startNanos, properties);
        }

        // feasible=true：Preparator 的 violations 和 common 的 issues 都是空的（common 只有 unassigned 才加 issue）
        // 即使 Preparator 有启发式告警也只当 warnings，不影响 feasible
        if (!violations.isEmpty()) {
            List<String> warnings = new ArrayList<>();
            warnings.add("规则引擎（委托 common）前置诊断有" + violations.size() + "项告警，但 common 引擎仍完成配载");
            warnings.addAll(metadata);
            return assembler.feasible(request, EngineName.RULE, EngineName.RULE,
                    bins, violations, warnings, startNanos, properties);
        }

        return assembler.feasible(request, EngineName.RULE, EngineName.RULE,
                bins, violations, metadata, startNanos, properties);
    }
}
