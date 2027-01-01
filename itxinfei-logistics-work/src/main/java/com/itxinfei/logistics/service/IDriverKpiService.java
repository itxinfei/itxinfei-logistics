package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.DriverKpiMonth;

import java.util.List;
import java.util.Map;

/**
 * 司机月度绩效（《79》卡 F ① / 《55》PER-01）。
 *
 * <p>只有两种动作：{@link #rebuild} 按月覆盖式重算快照，{@link #page} 读快照。
 * 读侧不做任何聚合，保证同一月份反复查看结果稳定、可对账。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
public interface IDriverKpiService extends IService<DriverKpiMonth> {

    /**
     * 按月重算司机绩效（同月重跑覆盖，幂等）。
     *
     * @param month      统计月份 yyyy-MM，空则取当前月
     * @param operatorId 操作人（写审计字段，可空）
     * @return { month, driverCount, sigma:{mean,std,samples,threshold}, rows, scopeNote }
     */
    Map<String, Object> rebuild(String month, Long operatorId);

    /**
     * 分页读快照。
     *
     * @param month    统计月份 yyyy-MM，空则查全部月份
     * @param driverId 司机 id，可空
     */
    IPage<DriverKpiMonth> page(Integer page, Integer pageSize, String month, Long driverId);

    /**
     * 月份汇总（页面顶部五格用，按整月全量算，不是当前页累加）。
     *
     * @param month 统计月份 yyyy-MM，空则取当前月
     * @return { driverCount, jobCount, onTimeRate, exceptionCount, claimAmount, flaggedCount, collected }
     */
    Map<String, Object> summary(String month);

    /**
     * 按任务 id 批量取计划/实际到达时间与所属运单（承运商绩效聚合用，卡 F ②）。
     *
     * <p>放在 work 域是因为时间字段在 {@code work_task_transport}，
     * 由取数方（web-manager）自己 join 承运商归属，避免 work 反向依赖 oms 的应付口径。</p>
     *
     * @param taskIds 任务 id 列表，空则返回空集合
     * @return [{taskId, transportOrderId, planArrivalTime, actualArrivalTime}]
     */
    List<Map<String, Object>> taskTimeliness(List<Long> taskIds);
}
