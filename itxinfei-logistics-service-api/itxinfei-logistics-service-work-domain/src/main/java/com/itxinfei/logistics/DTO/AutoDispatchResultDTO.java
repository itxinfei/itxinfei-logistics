package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;

/**
 * 取派件任务「自动派兜底」执行结果（D-43）。
 *
 * <p>用于定时任务日志与管理端手动触发回执，不入库。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class AutoDispatchResultDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 本轮扫描到的待兜底任务数（超时未分配 + 待人工分配）
     */
    private int scanned;

    /**
     * 成功指派数（CAS 更新成功）
     */
    private int assigned;

    /**
     * 无可用候选人工数（已转/确认为「待人工分配」）
     */
    private int manualRequired;

    /**
     * 并发冲突跳过数（任务已被其它请求改派，条件写失败）
     */
    private int conflict;

    /**
     * 异常跳过数（单条处理失败，不影响其它条目）
     */
    private int failed;
}
