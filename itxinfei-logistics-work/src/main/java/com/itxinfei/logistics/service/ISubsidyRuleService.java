package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.entity.SubsidyRule;

import java.util.List;

/**
 * 补贴规则 Service —— 111 村级按件补贴结算（《111》§SPEC-3）
 *
 * <p>本期只启用「按件」（{@code subsidyType=1}）：金额 = 单件金额 × 当月妥投件数。
 * 保存/启用时做互斥校验（用户 2026-12-29 拍板 mutex）：同层级 + 同经营性质 + 生效期重叠的
 * 两条按件规则不允许并存，命中即拒绝并回带冲突规则信息。</p>
 */
public interface ISubsidyRuleService {

    /**
     * 规则分页（name 模糊 / stationLevel / orgType / enabled，orderByDesc createTime）
     */
    Page<SubsidyRule> page(Integer page, Integer pageSize, String name,
                          Integer stationLevel, Integer orgType, Integer enabled);

    /**
     * 全部未删规则（启用状态下拉/匹配用）
     */
    List<SubsidyRule> listAll();

    /**
     * 单条详情
     *
     * @throws IllegalArgumentException 规则不存在
     */
    SubsidyRule detail(Long id);

    /**
     * 新增规则（互斥校验 + 边界校验）
     *
     * @throws IllegalArgumentException 参数非法或与在效按件规则适用范围重叠
     */
    SubsidyRule save(SubsidyRuleDTO dto, Long operatorId);

    /**
     * 更新规则（含启用/停用；启用时重跑互斥校验）
     *
     * @throws IllegalArgumentException 参数非法、规则不存在或与在效按件规则适用范围重叠
     */
    SubsidyRule update(SubsidyRuleDTO dto, Long operatorId);

    /**
     * 逻辑删除（已被未删结算单引用的规则拒绝删除）
     *
     * @return true=已删除
     * @throws IllegalArgumentException 规则不存在或被结算单引用
     */
    boolean remove(Long id);
}
