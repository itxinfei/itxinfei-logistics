package com.itxinfei.logistics.service;

import java.util.Map;

/**
 * 理赔超期升级提醒服务（《79》卡 B ②）
 *
 * <p>业务口径：异常理赔自登记起 {@code itxinfei-logistics.exception-claim.deadline-days}（默认 30）天
 * 未结案即视为超期。此前的实现只有「读时算超期 + 管理端超期筛选」——页面能标红，
 * 但没人被主动提醒，超期单会一直压在列表里。本服务按天扫描一次并投站内信，
 * 收件人为「登记人 + 财务角色」，形成升级链。</p>
 */
public interface IClaimOverdueEscalationService {

    /**
     * 扫描未结超期理赔单并投递升级提醒（同一天重复执行不会重复投递，由站内信幂等键兜住）。
     *
     * @return 统计：overdue=超期单数、pushed=本次新增投递数、duplicated=幂等命中数、
     *         skipped=异常跳过数、truncated=超出单次上限被截断的投递数
     */
    Map<String, Object> scanAndEscalate();
}
