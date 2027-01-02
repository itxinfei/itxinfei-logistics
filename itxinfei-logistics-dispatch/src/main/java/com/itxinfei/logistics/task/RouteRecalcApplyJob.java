package com.itxinfei.logistics.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.mapper.RoutePlanMapper;
import com.itxinfei.logistics.service.IRoutePlanService;
import com.itxinfei.logistics.service.IRouteRecalculationService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 路径重算建议自动生效任务（M3，《113》§SPEC-2 / §SPEC-3.1「3 分钟不驳回自动生效」）
 *
 * <p>扫描「待调度确认」且已超过确认窗口的排线，逐条应用建议线路并递增版本。
 * 建议被调度驳回的（recalc_status=3）不会被本任务扫到。</p>
 *
 * <p>Cron 建议在 xxl-job-admin 控制台按 JobHandler {@code routeRecalcApplyJob} 配置为
 * 每 1~5 分钟一次；重复执行安全（CAS 条件更新，已生效的不会二次处理）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class RouteRecalcApplyJob {

    /** 单轮扫描批量上限，避免一次捞太多行把内存与事务拖长 */
    private static final int SCAN_BATCH_SIZE = 100;

    /** 确认窗口（分钟），须与 RouteRecalculationServiceImpl 的 itxinfei-logistics.route-recalc.confirm-window-minutes 同值 */
    @Value("${itxinfei-logistics.route-recalc.confirm-window-minutes:3}")
    private long confirmWindowMinutes;

    @Autowired
    private IRoutePlanService routePlanService;

    @Autowired
    private RoutePlanMapper routePlanMapper;

    @Autowired
    private IRouteRecalculationService routeRecalculationService;

    /**
     * 本任务<b>不适用</b> {@code TenantJobSupport.canRun} 门禁：它自己用
     * {@code selectPendingTenantIds}（Mapper 侧忽略租户过滤）取「有待确认排线」的租户集合并逐个
     * {@code setTenantId} 执行，不依赖线程上下文。加门禁会让严格模式把「超窗口自动生效」整条链路跳过，
     * 待确认建议将永远停在 PENDING（与本任务设计目标直接冲突）。
     */
    @XxlJob("routeRecalcApplyJob")
    public void runJob() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(confirmWindowMinutes);
        int total = 0;
        try {
            // 调度线程没有 HTTP 头也没有线程租户上下文，直接按 disp_route_plan 扫描会被多租户拦截器
            // 拼上 tenant_id=0（TenantResolver 非严格模式回落值）而永远扫不到任何行；
            // 因此先取「有待确认排线」的租户列表（Mapper 侧忽略租户过滤），再逐租户设置上下文执行。
            List<Long> tenantIds = routePlanMapper.selectPendingTenantIds(deadline);
            for (Long tenantId : tenantIds) {
                TenantContextHolder.setTenantId(tenantId);
                try {
                    total += applyPendingOfCurrentTenant(deadline);
                } finally {
                    TenantContextHolder.clear();
                }
            }
            XxlJobHelper.handleSuccess("自动生效 " + total + " 条路线建议");
        } catch (Exception e) {
            log.error("[路径重算] 自动生效任务异常", e);
            XxlJobHelper.handleFail("任务异常: " + e.getMessage());
        }
    }

    /** 处理「当前线程租户」下已过窗口的待确认排线，返回实际生效条数 */
    private int applyPendingOfCurrentTenant(LocalDateTime deadline) {
        int total = 0;
        while (true) {
            List<RoutePlanEntity> pending = routePlanService.list(new LambdaQueryWrapper<RoutePlanEntity>()
                    .eq(RoutePlanEntity::getRecalcStatus, 1)
                    .lt(RoutePlanEntity::getPendingTime, deadline)
                    .last("limit " + SCAN_BATCH_SIZE));
            if (pending.isEmpty()) {
                break;
            }
            for (RoutePlanEntity plan : pending) {
                try {
                    routeRecalculationService.confirm(plan.getId(), null);
                    total++;
                } catch (Exception e) {
                    // 单条失败不拖累整轮：CAS 失败多为已被人工处理，其余记录后继续
                    log.warn("[路径重算] 自动生效单条失败: planId={}", plan.getId(), e);
                }
            }
            if (pending.size() < SCAN_BATCH_SIZE) {
                break;
            }
        }
        return total;
    }
}
