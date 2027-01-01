package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;

/**
 * 取派件任务自动派兜底（D-43：无人可派或超时未接时，系统按网点+负载自动派）。
 *
 * <p>只负责「超时未分配 → 同网点负载最低快递员」的兜底指派；抢单池不在本期范围。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface IAutoDispatchFallbackService {

    /**
     * 扫描超时未分配/待人工分配的取派任务并尝试自动指派。
     *
     * @param limit 本轮最多处理条数（>0）
     * @return 执行结果统计（扫描/指派/转人工/冲突/异常）
     */
    AutoDispatchResultDTO scanAndAssign(int limit);
}
