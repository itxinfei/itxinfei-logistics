package com.itxinfei.logistics.service;

/**
 * 在途改派宽限到期转人工服务（《85》批 16 · CAP-02 第 9 步）。
 *
 * <p>司机离岗时 work 侧写 {@code grace_until = now + 30min}；本服务由 dispatch 的
 * XXL-Job 定时拉取已到期的挂起任务，逐张货单登记调度异常单（{@code schedule_exception_order}），
 * 让人工调度看到并处理，随后回写清除 {@code grace_until} 防止下一轮重复捞取。</p>
 *
 * <p>拆分口径：扫描条件与货单/机构字段组装在 work（{@code /transport-task/internal/reassign-overdue}），
 * 登记动作在本域——异常单属 dispatch 的表，且登记接口按 orderId 幂等，天然容忍重扫。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface IReassignHandoverService {

    /**
     * 拉取宽限已到期的挂起任务并逐单登记调度异常单，成功后清除宽限标志。
     *
     * <p>单任务失败不影响其他任务；未完成的（缺机构/无货单/某单登记失败/清宽限失败）
     * 保留 {@code grace_until}，下一轮 cron 重试，避免「没登记上还被标记成已处理」而漏跟进。</p>
     *
     * @param limit 单次扫描上限，空则用 work 侧默认值（500）
     * @return 本轮成功转人工的任务数
     */
    int handoverOverdue(Integer limit);
}
