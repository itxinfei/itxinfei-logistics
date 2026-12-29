package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.SubsidyRule;
import com.itxinfei.logistics.entity.SubsidySettlement;
import com.itxinfei.logistics.entity.SubsidySettlementDetail;
import com.itxinfei.logistics.entity.SysOrgProjection;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.mapper.SubsidyRuleMapper;
import com.itxinfei.logistics.mapper.SubsidySettlementDetailMapper;
import com.itxinfei.logistics.mapper.SubsidySettlementMapper;
import com.itxinfei.logistics.mapper.SysOrgProjectionMapper;
import com.itxinfei.logistics.mapper.TaskPickupDispatchMapper;
import com.itxinfei.logistics.service.ISubsidySettlementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 补贴月结 Service 实现（111《111》§SPEC-3.2，口径 2026-12-22/12-24 拍板：按件固定金额）。
 *
 * <p>命中顺序：网点的 {@code sys_org.subsidy_rule_id} 指定规则优先；未指定或指定规则不可用时，
 * 才在通用规则中按「层级相容 + 经营性质相容 + 生效期覆盖该月」匹配。互斥校验保证了同一时刻
 * 通用按件规则两两范围不重叠，因此同一网点同一账期理论上至多命中一条通用规则；
 * 仍做了多命中兜底（取金额最大并告警），防止历史脏数据造成少算。</p>
 *
 * <p><b>重算安全性</b>：仅覆盖/删除「待审（status=0）」的单据，已审核单据一律保留并计数告警，
 * 避免批处理悄悄改写已确认的财务结果。{@code uk_subsidy_org_month} 不含 deleted 列，
 * 逻辑删除的旧行仍占唯一键，因此重算走「复用原行更新 / 新行插入」，不做软删重插。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubsidySettlementServiceImpl extends ServiceImpl<SubsidySettlementMapper, SubsidySettlement>
        implements ISubsidySettlementService {

    /** 派件任务类型（task_type=2） */
    private static final int TASK_TYPE_DISPATCH = 2;
    /** 任务已完成（status=4） */
    private static final int TASK_STATUS_FINISHED = 4;
    /** 已签收（sign_status=1） */
    private static final int SIGN_STATUS_SIGNED = 1;
    /** 网点启用（sys_org.status=1） */
    private static final int ORG_STATUS_ENABLED = 1;
    /** 单号前缀：补贴 BT + yyyyMM + 序号 */
    private static final String BIZ_TYPE_SUBSIDY_NO = "SUBSIDY_NO";
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMM");

    private final SubsidyRuleMapper subsidyRuleMapper;
    private final SubsidySettlementDetailMapper detailMapper;
    private final SysOrgProjectionMapper sysOrgProjectionMapper;
    private final TaskPickupDispatchMapper taskPickupDispatchMapper;
    private final DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> calculate(String statMonth, Long operatorId) {
        YearMonth month = parseMonth(statMonth);
        LocalDate monthStart = month.atDay(1);
        LocalDate monthEnd = month.atEndOfMonth();
        LocalDateTime from = monthStart.atStartOfDay();
        LocalDateTime to = monthEnd.atTime(23, 59, 59);

        // 候选网点：有行政层级（县/镇/村）且启用的机构；租户条件由 MP 拦截器注入
        List<SysOrgProjection> orgs = sysOrgProjectionMapper.selectList(
                new LambdaQueryWrapper<SysOrgProjection>()
                        .isNotNull(SysOrgProjection::getLevel)
                        .eq(SysOrgProjection::getStatus, ORG_STATUS_ENABLED)
                        .orderByAsc(SysOrgProjection::getId));
        if (orgs.isEmpty()) {
            log.warn("[补贴月结] 无可用网点，跳过：month={}", month.format(MONTH_FMT));
            return summary(month, 0, 0, 0, 0, 0, BigDecimal.ZERO);
        }

        // 本租户启用中的按件规则（一次取出，避免逐网点查库）
        List<SubsidyRule> rules = subsidyRuleMapper.selectList(new LambdaQueryWrapper<SubsidyRule>()
                .eq(SubsidyRule::getSubsidyType, SubsidyRule.TYPE_PER_PIECE)
                .eq(SubsidyRule::getEnabled, 1));

        int settled = 0;
        int belowThreshold = 0;
        int noRule = 0;
        int skippedAudited = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;

        for (SysOrgProjection org : orgs) {
            Hit hit = matchRule(org, rules, monthStart, monthEnd);
            if (hit == null) {
                noRule++;
                continue;
            }
            List<TaskPickupDispatch> tasks = countDispatch(org.getId(), from, to);
            int pieceCount = tasks.size();
            Integer minCount = hit.rule.getMinCount();
            if (minCount != null && minCount > 0 && pieceCount < minCount) {
                belowThreshold++;
                log.warn("[补贴月结] 未达门槛不出单: org={}, rule={}, 件数={}, 门槛={}",
                        org.getName(), hit.rule.getName(), pieceCount, minCount);
                continue;
            }

            BigDecimal unitAmount = hit.rule.getAmount();
            BigDecimal amount = unitAmount.multiply(BigDecimal.valueOf(pieceCount));

            // 已存在结算单：只允许重算待审单，已审单不动
            SubsidySettlement existing = findExisting(org.getId(), month.format(MONTH_FMT));
            if (existing != null && existing.getStatus() != null
                    && existing.getStatus() == SubsidySettlement.STATUS_AUDITED) {
                skippedAudited++;
                log.warn("[补贴月结] 已审核单据不重算: settleNo={}, org={}, month={}",
                        existing.getSettleNo(), org.getName(), month.format(MONTH_FMT));
                continue;
            }

            LocalDateTime now = LocalDateTime.now();
            SubsidySettlement settlement;
            boolean isNew = existing == null;
            if (isNew) {
                settlement = new SubsidySettlement();
                settlement.setSettleNo(nextSettleNo(month));
                settlement.setCreateBy(operatorId);
                settlement.setCreateTime(now);
            } else {
                settlement = existing;
                // 复用原行：清空旧明细后重建，保证与本次计算一致
                detailMapper.delete(new LambdaQueryWrapper<SubsidySettlementDetail>()
                        .eq(SubsidySettlementDetail::getSettlementId, settlement.getId()));
            }
            settlement.setOrgId(org.getId());
            settlement.setRuleId(hit.rule.getId());
            settlement.setStatMonth(month.format(MONTH_FMT));
            settlement.setPieceCount(pieceCount);
            settlement.setUnitAmount(unitAmount);
            settlement.setAmount(amount);
            settlement.setStatus(SubsidySettlement.STATUS_PENDING);
            settlement.setRemark(hit.designated ? "指定规则：" + hit.rule.getName()
                    : "通用规则：" + hit.rule.getName());
            settlement.setUpdateBy(operatorId);
            settlement.setUpdateTime(now);
            if (isNew) {
                baseMapper.insert(settlement);
            } else {
                baseMapper.updateById(settlement);
            }

            List<SubsidySettlementDetail> details = new ArrayList<>(tasks.size());
            for (TaskPickupDispatch task : tasks) {
                SubsidySettlementDetail d = new SubsidySettlementDetail();
                d.setSettlementId(settlement.getId());
                d.setPickupDispatchTaskId(task.getId());
                d.setOrderId(task.getOrderId());
                d.setSignTime(task.getActualEndTime());
                d.setCreateTime(now);
                d.setUpdateTime(now);
                details.add(d);
            }
            details.forEach(detailMapper::insert);

            settled++;
            totalAmount = totalAmount.add(amount);
            log.info("[补贴月结] {}: settleNo={}, org={}, rule={}, 件数={}, 金额={}",
                    isNew ? "出单" : "重算", settlement.getSettleNo(), org.getName(),
                    hit.rule.getName(), pieceCount, amount);
        }

        Map<String, Object> result = summary(month, orgs.size(), settled, belowThreshold,
                noRule, skippedAudited, totalAmount);
        log.warn("[补贴月结] 完成: {}", result);
        return result;
    }

    @Override
    public Page<SubsidySettlement> page(Integer page, Integer pageSize, String settleNo, Long orgId,
                                        Long ruleId, Integer status, String statMonth) {
        Page<SubsidySettlement> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<SubsidySettlement> wrapper = new LambdaQueryWrapper<SubsidySettlement>()
                .like(settleNo != null && !settleNo.isBlank(), SubsidySettlement::getSettleNo, settleNo)
                .eq(orgId != null, SubsidySettlement::getOrgId, orgId)
                .eq(ruleId != null, SubsidySettlement::getRuleId, ruleId)
                .eq(status != null, SubsidySettlement::getStatus, status)
                .eq(statMonth != null && !statMonth.isBlank(), SubsidySettlement::getStatMonth, statMonth)
                .orderByDesc(SubsidySettlement::getCreateTime);
        return baseMapper.selectPage(p, wrapper);
    }

    @Override
    public Map<String, Object> detail(Long id) {
        SubsidySettlement settlement = baseMapper.selectById(id);
        if (settlement == null) {
            throw new IllegalArgumentException("补贴结算单不存在: " + id);
        }
        Map<String, Object> vo = new HashMap<>();
        vo.put("settlement", settlement);
        vo.put("details", listDetails(id));
        SubsidyRule rule = settlement.getRuleId() == null
                ? null : subsidyRuleMapper.selectById(settlement.getRuleId());
        vo.put("ruleName", rule == null ? null : rule.getName());
        return vo;
    }

    @Override
    public boolean approve(Long id, String auditRemark, Long operatorId) {
        SubsidySettlement before = baseMapper.selectById(id);
        boolean ok = baseMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<SubsidySettlement>()
                        .eq(SubsidySettlement::getId, id)
                        .eq(SubsidySettlement::getStatus, SubsidySettlement.STATUS_PENDING)
                        .set(SubsidySettlement::getStatus, SubsidySettlement.STATUS_AUDITED)
                        .set(SubsidySettlement::getAuditRemark, auditRemark)
                        .set(SubsidySettlement::getUpdateBy, operatorId)
                        .set(SubsidySettlement::getUpdateTime, LocalDateTime.now())) > 0;
        if (ok && before != null) {
            log.info("[补贴月结] 审核通过: id={}, settleNo={}, operator={}", id, before.getSettleNo(), operatorId);
        }
        return ok;
    }

    @Override
    public List<SubsidySettlementDetail> listDetails(Long settlementId) {
        return detailMapper.selectList(new LambdaQueryWrapper<SubsidySettlementDetail>()
                .eq(SubsidySettlementDetail::getSettlementId, settlementId)
                .orderByAsc(SubsidySettlementDetail::getId));
    }

    /**
     * 规则命中：指定规则优先（存在、启用、按件、生效期覆盖该月），否则通用规则匹配。
     *
     * @return 命中结果（含是否指定规则）；无命中返回 null
     */
    private Hit matchRule(SysOrgProjection org, List<SubsidyRule> rules,
                          LocalDate monthStart, LocalDate monthEnd) {
        if (org.getSubsidyRuleId() != null) {
            for (SubsidyRule rule : rules) {
                if (rule.getId().equals(org.getSubsidyRuleId()) && covers(rule, monthStart, monthEnd)) {
                    return new Hit(rule, true);
                }
            }
            log.warn("[补贴月结] 网点指定规则不可用（不存在/停用/不覆盖该月），回落通用匹配: org={}, ruleId={}",
                    org.getName(), org.getSubsidyRuleId());
        }
        List<SubsidyRule> matched = new ArrayList<>();
        for (SubsidyRule rule : rules) {
            if (!covers(rule, monthStart, monthEnd)) {
                continue;
            }
            if (!levelCompatible(rule.getStationLevel(), org.getLevel())
                    || !orgTypeCompatible(rule.getOrgType(), org.getBizMode())) {
                continue;
            }
            matched.add(rule);
        }
        if (matched.isEmpty()) {
            return null;
        }
        // 互斥校验保证同一范围至多一条；此处兜底历史脏数据，取金额最大者
        SubsidyRule best = matched.get(0);
        for (SubsidyRule rule : matched) {
            if (rule.getAmount() != null && best.getAmount() != null
                    && rule.getAmount().compareTo(best.getAmount()) > 0) {
                best = rule;
            }
        }
        if (matched.size() > 1) {
            log.warn("[补贴月结] 同网点同月命中多条通用规则（历史脏数据），取金额最大: org={}, 命中={}",
                    org.getName(), matched.stream().map(SubsidyRule::getName).toList());
        }
        return new Hit(best, false);
    }

    /** 生效期覆盖：规则 from <= 月末 且 （to 为空=长期 或 to >= 月初） */
    private boolean covers(SubsidyRule rule, LocalDate monthStart, LocalDate monthEnd) {
        LocalDate from = rule.getEffectiveFrom();
        if (from == null || from.isAfter(monthEnd)) {
            return false;
        }
        LocalDate to = rule.getEffectiveTo();
        return to == null || !to.isBefore(monthStart);
    }

    /** 层级相容：任一为 0（全部）或相等 */
    private boolean levelCompatible(Integer ruleLevel, Integer orgLevel) {
        int a = ruleLevel == null ? 0 : ruleLevel;
        int b = orgLevel == null ? 0 : orgLevel;
        return a == 0 || b == 0 || a == b;
    }

    /** 经营性质相容：任一为 0（全部）或相等（编码对齐 sys_org.biz_mode） */
    private boolean orgTypeCompatible(Integer ruleOrgType, Integer orgBizMode) {
        int a = ruleOrgType == null ? 0 : ruleOrgType;
        int b = orgBizMode == null ? 0 : orgBizMode;
        return a == 0 || b == 0 || a == b;
    }

    /**
     * 妥投件数：派件任务 + 已完成 + 已签收 + actual_end_time 落账期。
     */
    private List<TaskPickupDispatch> countDispatch(Long orgId, LocalDateTime from, LocalDateTime to) {
        return taskPickupDispatchMapper.selectList(new LambdaQueryWrapper<TaskPickupDispatch>()
                .eq(TaskPickupDispatch::getOrgId, orgId)
                .eq(TaskPickupDispatch::getTaskType, TASK_TYPE_DISPATCH)
                .eq(TaskPickupDispatch::getStatus, TASK_STATUS_FINISHED)
                .eq(TaskPickupDispatch::getSignStatus, SIGN_STATUS_SIGNED)
                .ge(TaskPickupDispatch::getActualEndTime, from)
                .le(TaskPickupDispatch::getActualEndTime, to)
                .orderByAsc(TaskPickupDispatch::getId));
    }

    private SubsidySettlement findExisting(Long orgId, String statMonth) {
        return baseMapper.selectOne(new LambdaQueryWrapper<SubsidySettlement>()
                .eq(SubsidySettlement::getOrgId, orgId)
                .eq(SubsidySettlement::getStatMonth, statMonth)
                .last("LIMIT 1"));
    }

    private YearMonth parseMonth(String statMonth) {
        if (statMonth == null || statMonth.isBlank()) {
            return YearMonth.now().minusMonths(1);
        }
        try {
            return YearMonth.parse(statMonth.trim(), MONTH_FMT);
        } catch (Exception e) {
            throw new IllegalArgumentException("账期格式应为 yyyy-MM，实际: " + statMonth);
        }
    }

    /**
     * 结算单号：BT+yyyyMM+月内序号。序号走 work_biz_seq 原子取号，
     * 替代「按前缀计数+1」——后者并发建单必撞 uk_subsidy_no。
     */
    private String nextSettleNo(YearMonth month) {
        String date = month.format(NO_DATE);
        long seq = nextBizSeq(BIZ_TYPE_SUBSIDY_NO, date);
        return "BT" + date + String.format("%03d", seq);
    }

    /**
     * 业务单号原子取号：INSERT ... ON DUPLICATE KEY UPDATE 由行锁保证同一 (biz_type, seq_date)
     * 严格递增、不重号；随后直读 current_value，避开 LAST_INSERT_ID() 在「当天首个号」返回自增主键的坑。
     */
    private long nextBizSeq(String bizType, String date) {
        jdbc().update("INSERT INTO work_biz_seq(biz_type, seq_date, current_value) VALUES(?,?,1) "
                        + "ON DUPLICATE KEY UPDATE current_value = current_value + 1",
                bizType, date);
        Long v = jdbc().queryForObject(
                "SELECT current_value FROM work_biz_seq WHERE biz_type=? AND seq_date=?",
                Long.class, bizType, date);
        return v == null ? 1L : v;
    }

    private Map<String, Object> summary(YearMonth month, int orgTotal, int settled, int belowThreshold,
                                        int noRule, int skippedAudited, BigDecimal totalAmount) {
        Map<String, Object> m = new HashMap<>(8);
        m.put("month", month.format(MONTH_FMT));
        m.put("orgTotal", orgTotal);
        m.put("settledCount", settled);
        m.put("belowThresholdCount", belowThreshold);
        m.put("noRuleCount", noRule);
        m.put("skippedAuditedCount", skippedAudited);
        m.put("totalAmount", totalAmount);
        return m;
    }

    /** 规则命中结果（含来源标记，供备注留痕） */
    private static final class Hit {
        private final SubsidyRule rule;
        private final boolean designated;

        private Hit(SubsidyRule rule, boolean designated) {
            this.rule = rule;
            this.designated = designated;
        }
    }
}
