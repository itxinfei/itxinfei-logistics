package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.SubsidySettlement;
import com.itxinfei.logistics.entity.SubsidySettlementDetail;

import java.util.List;
import java.util.Map;

/**
 * 补贴月结 Service —— 111 村级按件补贴（《111》§SPEC-3.2）
 *
 * <p>口径：每月按「网点 × 账期」出结算单，妥投件数取
 * {@code work_pickup_dispatch_task}（task_type=2 派件、status=4 已完成、sign_status=1 已签收、
 * actual_end_time 落账期），金额 = 单件金额 × 件数；未达规则 min_count 不出单。
 * 规则命中：先取 {@code sys_org.subsidy_rule_id} 指定规则，未指定再匹配通用规则
 * （层级相容 + 经营性质相容 + 生效期覆盖该月）。</p>
 */
public interface ISubsidySettlementService {

    /**
     * 月结计算/重算：按账期为全部「有层级且启用」的网点生成或覆盖结算单。
     *
     * @param statMonth  账期 yyyy-MM；空=上一自然月
     * @param operatorId 操作人（系统任务为 null）
     * @return 统计信息：month/orgTotal/settledCount/belowThresholdCount/noRuleCount/totalAmount
     * @throws IllegalArgumentException 账期格式非法
     */
    Map<String, Object> calculate(String statMonth, Long operatorId);

    /**
     * 结算单分页（settleNo 模糊 / orgId / ruleId / status / statMonth，orderByDesc createTime）
     */
    Page<SubsidySettlement> page(Integer page, Integer pageSize, String settleNo, Long orgId,
                                 Long ruleId, Integer status, String statMonth);

    /**
     * 详情：结算头 + 逐单派件明细 + 命中规则名
     *
     * @throws IllegalArgumentException 结算单不存在
     */
    Map<String, Object> detail(Long id);

    /**
     * 审核 0→1（条件 UPDATE，状态已变化返回 false）
     */
    boolean approve(Long id, String auditRemark, Long operatorId);

    /**
     * 明细列表（详情页用）
     */
    List<SubsidySettlementDetail> listDetails(Long settlementId);
}
