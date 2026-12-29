package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.entity.SubsidyRule;
import com.itxinfei.logistics.entity.SubsidySettlement;
import com.itxinfei.logistics.mapper.SubsidyRuleMapper;
import com.itxinfei.logistics.mapper.SubsidySettlementMapper;
import com.itxinfei.logistics.service.ISubsidyRuleService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 补贴规则 Service 实现（111《111》§SPEC-3）。
 *
 * <p>互斥口径（用户 2026-12-29 拍板）：<b>同层级相容 + 同经营性质相容 + 生效期重叠</b>的两条
 * 「启用中的按件规则」不允许并存。层级/经营性质为 0 表示「全部」，与任何值都相容；
 * 生效止为空表示长期有效。区间重叠无法用唯一键表达，只能应用层校验，
 * 并发窗口由「规则保存属低频运营操作」兜住，与司机结算幂等同一取舍。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubsidyRuleServiceImpl extends ServiceImpl<SubsidyRuleMapper, SubsidyRule>
        implements ISubsidyRuleService {

    /** 币种缺省值 */
    private static final String DEFAULT_CURRENCY = "CNY";
    /** 逻辑删除标记（与实体 @TableLogic 同步，仅供显式条件使用） */
    private static final int NOT_DELETED = 0;

    private final SubsidySettlementMapper subsidySettlementMapper;

    @Override
    public Page<SubsidyRule> page(Integer page, Integer pageSize, String name,
                                 Integer stationLevel, Integer orgType, Integer enabled) {
        Page<SubsidyRule> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<SubsidyRule> wrapper = new LambdaQueryWrapper<SubsidyRule>()
                .like(name != null && !name.isBlank(), SubsidyRule::getName, name)
                .eq(stationLevel != null, SubsidyRule::getStationLevel, stationLevel)
                .eq(orgType != null, SubsidyRule::getOrgType, orgType)
                .eq(enabled != null, SubsidyRule::getEnabled, enabled)
                .orderByDesc(SubsidyRule::getCreateTime);
        return baseMapper.selectPage(p, wrapper);
    }

    @Override
    public List<SubsidyRule> listAll() {
        return baseMapper.selectList(new LambdaQueryWrapper<SubsidyRule>()
                .orderByDesc(SubsidyRule::getEnabled)
                .orderByAsc(SubsidyRule::getStationLevel)
                .orderByAsc(SubsidyRule::getId));
    }

    @Override
    public SubsidyRule detail(Long id) {
        SubsidyRule rule = baseMapper.selectById(id);
        if (rule == null) {
            throw new IllegalArgumentException("补贴规则不存在: " + id);
        }
        return rule;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SubsidyRule save(SubsidyRuleDTO dto, Long operatorId) {
        if (dto == null) {
            throw new IllegalArgumentException("规则内容不能为空");
        }
        SubsidyRule rule = new SubsidyRule();
        apply(dto, rule);
        rule.setCreateBy(operatorId);
        rule.setUpdateBy(operatorId);
        LocalDateTime now = LocalDateTime.now();
        rule.setCreateTime(now);
        rule.setUpdateTime(now);
        baseMapper.insert(rule);
        log.info("[补贴规则] 新增: id={}, name={}, type={}, amount={}, {}/{}, effective={}~{}, enabled={}",
                rule.getId(), rule.getName(), rule.getSubsidyType(), rule.getAmount(),
                rule.getStationLevel(), rule.getOrgType(), rule.getEffectiveFrom(),
                rule.getEffectiveTo(), rule.getEnabled());
        return rule;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SubsidyRule update(SubsidyRuleDTO dto, Long operatorId) {
        if (dto == null || dto.getId() == null) {
            throw new IllegalArgumentException("规则ID必填");
        }
        SubsidyRule rule = baseMapper.selectById(dto.getId());
        if (rule == null) {
            throw new IllegalArgumentException("补贴规则不存在: " + dto.getId());
        }
        apply(dto, rule);
        rule.setUpdateBy(operatorId);
        rule.setUpdateTime(LocalDateTime.now());
        baseMapper.updateById(rule);
        log.info("[补贴规则] 更新: id={}, name={}, amount={}, {}/{}, effective={}~{}, enabled={}",
                rule.getId(), rule.getName(), rule.getAmount(), rule.getStationLevel(),
                rule.getOrgType(), rule.getEffectiveFrom(), rule.getEffectiveTo(), rule.getEnabled());
        return rule;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean remove(Long id) {
        SubsidyRule rule = baseMapper.selectById(id);
        if (rule == null) {
            throw new IllegalArgumentException("补贴规则不存在: " + id);
        }
        // 历史结算单引用检查：删除规则会让已出单据的规则名/金额失去来源，先拒绝让人工核对
        Long used = subsidySettlementMapper.selectCount(new LambdaQueryWrapper<SubsidySettlement>()
                .eq(SubsidySettlement::getRuleId, id));
        if (used != null && used > 0) {
            throw new IllegalArgumentException("该规则已被 " + used + " 张补贴结算单引用，不能删除");
        }
        return baseMapper.deleteById(id) > 0;
    }

    /**
     * DTO → 实体并做边界校验与互斥校验。
     * 校验顺序：基础字段 → 类型/金额 → 生效期 → （启用时）互斥。
     */
    private void apply(SubsidyRuleDTO dto, SubsidyRule rule) {
        String name = trimToNull(dto.getName());
        if (name == null) {
            throw new IllegalArgumentException("规则名必填");
        }
        rule.setName(name);

        Integer type = dto.getSubsidyType();
        if (type == null) {
            throw new IllegalArgumentException("补贴类型必填");
        }
        if (type != SubsidyRule.TYPE_PER_PIECE) {
            // 《111》§SPEC-3 顶部拍板：本期只启用按件，其余三类保留枚举不实现
            throw new IllegalArgumentException("本期仅支持按件补贴（subsidyType=1），其它类型暂未开放");
        }
        rule.setSubsidyType(type);

        BigDecimal amount = dto.getAmount();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("单件金额必填且不能为负");
        }
        rule.setAmount(amount);
        rule.setCurrency(trimToNull(dto.getCurrency()) == null ? DEFAULT_CURRENCY : trimToNull(dto.getCurrency()));

        Integer minCount = dto.getMinCount();
        if (minCount != null && minCount < 0) {
            throw new IllegalArgumentException("最低件数门槛不能为负");
        }
        rule.setMinCount(minCount);

        rule.setStationLevel(normalizeAll(dto.getStationLevel()));
        rule.setOrgType(normalizeAll(dto.getOrgType()));

        LocalDate from = dto.getEffectiveFrom();
        if (from == null) {
            throw new IllegalArgumentException("生效起必填");
        }
        LocalDate to = dto.getEffectiveTo();
        if (to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("生效起不能晚于生效止");
        }
        rule.setEffectiveFrom(from);
        rule.setEffectiveTo(to);

        rule.setEnabled(dto.getEnabled() == null ? 0 : dto.getEnabled());
        rule.setRemark(trimToNull(dto.getRemark()));

        // 仅在「启用」状态下做互斥：停用的规则不参与月结匹配，允许并存以便随时切换
        if (rule.getEnabled() != null && rule.getEnabled() == 1) {
            checkMutex(rule);
        }
    }

    /**
     * 互斥校验：同租户、未删、启用中、按件、非自身的规则里，找适用范围相交者。
     * 命中抛异常并回带冲突规则的可读描述，便于运营直接定位。
     */
    private void checkMutex(SubsidyRule rule) {
        List<SubsidyRule> candidates = baseMapper.selectList(new LambdaQueryWrapper<SubsidyRule>()
                .eq(SubsidyRule::getSubsidyType, SubsidyRule.TYPE_PER_PIECE)
                .eq(SubsidyRule::getEnabled, 1)
                .ne(rule.getId() != null, SubsidyRule::getId, rule.getId()));
        for (SubsidyRule other : candidates) {
            if (!levelCompatible(rule, other) || !orgTypeCompatible(rule, other)
                    || !effectiveOverlap(rule, other)) {
                continue;
            }
            throw new IllegalArgumentException("与已启用的按件规则[" + other.getName() + "]适用范围重叠"
                    + "（层级" + levelText(other.getStationLevel())
                    + "/性质" + orgTypeText(other.getOrgType())
                    + "/生效" + other.getEffectiveFrom() + "~"
                    + (other.getEffectiveTo() == null ? "长期" : other.getEffectiveTo())
                    + "），同范围只允许一条按件规则，请先停用或调整生效期");
        }
    }

    /** 层级相容：任一为 0（全部）或相等 */
    private boolean levelCompatible(SubsidyRule a, SubsidyRule b) {
        int la = a.getStationLevel() == null ? 0 : a.getStationLevel();
        int lb = b.getStationLevel() == null ? 0 : b.getStationLevel();
        return la == 0 || lb == 0 || la == lb;
    }

    /** 经营性质相容：任一为 0（全部）或相等 */
    private boolean orgTypeCompatible(SubsidyRule a, SubsidyRule b) {
        int oa = a.getOrgType() == null ? 0 : a.getOrgType();
        int ob = b.getOrgType() == null ? 0 : b.getOrgType();
        return oa == 0 || ob == 0 || oa == ob;
    }

    /**
     * 生效期重叠：a.from <= b.to（b.to 空=无穷）且 a.to（空=无穷）>= b.from。
     */
    private boolean effectiveOverlap(SubsidyRule a, SubsidyRule b) {
        LocalDate aFrom = a.getEffectiveFrom();
        LocalDate aTo = a.getEffectiveTo();
        LocalDate bFrom = b.getEffectiveFrom();
        LocalDate bTo = b.getEffectiveTo();
        if (aFrom == null || bFrom == null) {
            return false;
        }
        boolean leftOk = bTo == null || !aFrom.isAfter(bTo);
        boolean rightOk = aTo == null || !aTo.isBefore(bFrom);
        return leftOk && rightOk;
    }

    /** null / 空白统一按 0（全部）处理 */
    private int normalizeAll(Integer v) {
        return v == null ? 0 : v;
    }

    private String trimToNull(String v) {
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }

    private String levelText(Integer level) {
        if (level == null || level == 0) {
            return "全部";
        }
        switch (level) {
            case 1:
                return "县级";
            case 2:
                return "镇级";
            case 3:
                return "村级";
            default:
                return String.valueOf(level);
        }
    }

    private String orgTypeText(Integer orgType) {
        if (orgType == null || orgType == 0) {
            return "全部";
        }
        switch (orgType) {
            case 1:
                return "自营";
            case 2:
                return "加盟";
            case 3:
                return "合作自提点";
            case 4:
                return "自提柜";
            case 5:
                return "快递代收点";
            default:
                return String.valueOf(orgType);
        }
    }
}
