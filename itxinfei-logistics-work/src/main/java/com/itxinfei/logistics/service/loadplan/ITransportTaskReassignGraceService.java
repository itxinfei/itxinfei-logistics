package com.itxinfei.logistics.service.loadplan;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 在途改派宽限扫描服务（《85》批 16 · CAP-02 第 9 步）。
 *
 * <p>司机离岗时 {@code TransportTaskReassignFlagService#pauseByDriver} 会写入
 * {@code grace_until = now + 30min}；到期仍未返岗的任务由 dispatch 定时任务捞出，
 * 转「在途人工」——逐张货单登记调度异常单，并回写 {@code grace_until = null}
 * 防止下一轮重复捞取（{@code reassign_pending} 保留为「待人工」标志）。</p>
 *
 * <p>为什么跨服务走 Feign 而不让 dispatch 直读 {@code work_task_transport}：
 * 该表属 work 域，扫描条件（宽限语义）与货单/机构字段的组装都在 work 侧完成，
 * 避免把 work 的表结构泄漏给调度域。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface ITransportTaskReassignGraceService {

    /** 单次扫描上限默认值（与 {@code etaOverdue} 内部端点口径一致） */
    int DEFAULT_LIMIT = 500;

    /**
     * 查询宽限已到期的挂起任务。
     *
     * @param now   到期判定的时间基准，空则取服务端当前时间
     * @param limit 单次上限，空/非正数按 {@link #DEFAULT_LIMIT} 兜底且不超过它
     * @return 字段集：taskId / truckId / startOrgId / endOrgId / pauseReason / graceUntil / orderIds
     */
    List<Map<String, Object>> listOverdue(LocalDateTime now, Integer limit);

    /**
     * 标记某任务的宽限期已处理（清空 {@code grace_until}），下轮不再被扫描命中。
     *
     * <p>只清宽限、不清 {@code reassign_pending}：后者是「仍在等人工」的状态位，
     * 人工改派成功或车辆/司机恢复时才由对应链路清除。</p>
     *
     * @return 是否确有行被更新（含幂等：重复调用返回 false）
     */
    boolean markHandoverDone(Long taskId);

    /**
     * 列出所有「改派挂起中」的任务（供管理端改派联动面板展示）。
     *
     * <p>与 {@link #listOverdue} 同源同字段，差别只在筛选：本方法<b>不限宽限是否到期</b>
     * （含未到期宽限与无宽限的故障类挂起），好让运营看到全貌；{@code graceUntil} 为空即
     * 「无宽限」或「宽限已转人工」，配合 {@code reassignPending} 一同判断。</p>
     *
     * @param limit 单次上限，空/非正数按 {@link #DEFAULT_LIMIT} 兜底且不超过它
     * @return 字段集：taskId / truckId / startOrgId / endOrgId / taskStatus / pauseReason /
     *         graceUntil / orderIds
     */
    List<Map<String, Object>> listPendingManual(Integer limit);
}
