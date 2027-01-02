package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.DriverSettlement;
import com.itxinfei.logistics.entity.DriverSettlementDetail;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.DriverSettlementDetailMapper;
import com.itxinfei.logistics.mapper.DriverSettlementMapper;
import com.itxinfei.logistics.service.IDriverSettlementService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 司机趟次结算 Service 实现（FIN-2，《21》§FIN-2 第一期定稿 2026-10-20）
 *
 * <p>趟次=司机结算天然单位：归集 work_driver_job.status=4 按 actualArrivalTime∈period；
 * 每趟金额=yml {@code xinfei.settlement.trip-fee}（缺省 0，禁硬编码），
 * 底薪/补贴/扣款为生成时手工调差项；应发=底薪+趟次费+补贴-扣款。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DriverSettlementServiceImpl extends ServiceImpl<DriverSettlementMapper, DriverSettlement>
        implements IDriverSettlementService {

    /** 司机作业单已完成（DriverJob.status=4，《07》§四） */
    private static final int JOB_STATUS_FINISHED = 4;
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 每趟固定费率（yml xinfei.settlement.trip-fee，缺省 0） */
    @Value("${xinfei.settlement.trip-fee:0}")
    private BigDecimal tripFeePerTrip;

    private final DriverJobMapper driverJobMapper;
    private final DriverSettlementDetailMapper detailMapper;
    private final DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DriverSettlement generate(Long driverId, LocalDate periodStart, LocalDate periodEnd,
                                     BigDecimal baseWage, BigDecimal allowance,
                                     BigDecimal deduction, Integer payMode,
                                     BigDecimal rateValue, String remark, Long operatorId) {
        if (driverId == null || periodStart == null || periodEnd == null) {
            throw new IllegalArgumentException("司机/账期起止必填");
        }
        if (periodStart.isAfter(periodEnd)) {
            throw new IllegalArgumentException("账期起不能晚于账期止");
        }
        int mode = payMode == null ? DriverSettlement.PAY_MODE_FIXED : payMode;
        if (mode != DriverSettlement.PAY_MODE_FIXED
                && mode != DriverSettlement.PAY_MODE_MILEAGE
                && mode != DriverSettlement.PAY_MODE_COMMISSION) {
            throw new IllegalArgumentException("计酬模式仅支持 1固定每趟 / 2按里程 / 3按提成");
        }
        BigDecimal rate = resolveRate(mode, rateValue);
        baseWage = nonNegative(baseWage, "底薪");
        allowance = nonNegative(allowance, "补贴");
        deduction = nonNegative(deduction, "扣款");

        // 幂等：同司机账期重叠的未删结算单存在则拒绝并返回已有单号
        DriverSettlement existing = baseMapper.selectOne(new LambdaQueryWrapper<DriverSettlement>()
                .eq(DriverSettlement::getDriverId, driverId)
                .le(DriverSettlement::getPeriodStart, periodEnd)
                .ge(DriverSettlement::getPeriodEnd, periodStart)
                .last("LIMIT 1"));
        if (existing != null) {
            throw new IllegalArgumentException("该司机在账期内已有结算单: " + existing.getSettleNo());
        }

        List<DriverJob> jobs = collectableJobs(List.of(driverId), periodStart, periodEnd);
        if (jobs.isEmpty()) {
            throw new IllegalArgumentException("该司机在账期内无可结算趟次");
        }

        // 按模式一次性取本批趟次的计酬基数，避免逐趟 N+1 查询
        Map<Long, BigDecimal> basisByTask = basisValues(mode, jobs);
        List<DriverSettlementDetail> details = new ArrayList<>(jobs.size());
        BigDecimal tripFeeTotal = BigDecimal.ZERO;
        LocalDateTime now = LocalDateTime.now();
        for (DriverJob job : jobs) {
            BigDecimal basis = basisOf(mode, job.getTaskTransportId(), basisByTask);
            BigDecimal amount = amountOf(mode, basis, rate);
            tripFeeTotal = tripFeeTotal.add(amount);

            DriverSettlementDetail d = new DriverSettlementDetail();
            d.setTaskTransportId(job.getTaskTransportId());
            d.setDriverJobId(job.getId());
            d.setBasisValue(basis);
            d.setPayMode(mode);
            d.setRateValue(rate);
            d.setAmount(amount);
            if (mode != DriverSettlement.PAY_MODE_FIXED && basis.compareTo(BigDecimal.ZERO) == 0) {
                d.setRemark(mode == DriverSettlement.PAY_MODE_MILEAGE
                        ? "线路里程未登记或为0，本趟计酬0" : "该趟无关联订单金额，本趟计酬0");
            }
            d.setCreateBy(operatorId);
            d.setUpdateBy(operatorId);
            d.setCreateTime(now);
            d.setUpdateTime(now);
            details.add(d);
        }

        BigDecimal total = baseWage.add(tripFeeTotal).add(allowance).subtract(deduction);
        if (total.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("应发金额不能为负，请核对扣款");
        }

        LocalDateTime settleNow = LocalDateTime.now();
        DriverSettlement settlement = new DriverSettlement();
        settlement.setSettleNo(nextSettleNo(settleNow));
        settlement.setDriverId(driverId);
        settlement.setPeriodStart(periodStart);
        settlement.setPeriodEnd(periodEnd);
        settlement.setTripCount(jobs.size());
        settlement.setPayMode(mode);
        settlement.setRateValue(rate);
        settlement.setBaseWage(baseWage);
        settlement.setTripFee(tripFeeTotal);
        settlement.setAllowance(allowance);
        settlement.setDeduction(deduction);
        settlement.setTotalAmount(total);
        settlement.setStatus(DriverSettlement.STATUS_PENDING);
        settlement.setRemark(remark);
        settlement.setCreateBy(operatorId);
        settlement.setUpdateBy(operatorId);
        settlement.setCreateTime(settleNow);
        settlement.setUpdateTime(settleNow);
        try {
            baseMapper.insert(settlement);
        } catch (DuplicateKeyException e) {
            // uk_tenant_driver_period：同司机同账期的并发建单由库级唯一键兜底（R-work-006）；
            // uk_settle_no：取号已原子化，仍兜底并发/历史撞号。两者都转业务提示而不是 500
            log.info("司机结算单并发建单触发唯一键: settleNo={}, driverId={}, period={}~{}",
                    settlement.getSettleNo(), driverId, periodStart, periodEnd);
            throw new IllegalArgumentException("该司机在此账期已有结算单，请勿重复提交");
        }

        for (DriverSettlementDetail d : details) {
            d.setSettlementId(settlement.getId());
        }
        try {
            details.forEach(detailMapper::insert);
        } catch (DuplicateKeyException e) {
            // uk_settle_job：同一趟次被并发归入本单时兜底，转成业务提示而不是 500
            log.info("司机结算明细并发写入触发唯一键: settleNo={}, size={}", settlement.getSettleNo(), details.size());
            throw new IllegalArgumentException("趟次明细写入冲突，请重试");
        }
        log.info("[司机结算] 生成成功: settleNo={}, driverId={}, period={}~{}, trips={}, payMode={}, total={}",
                settlement.getSettleNo(), driverId, periodStart, periodEnd, jobs.size(), mode, total);
        return settlement;
    }

    /** 固定模式缺省单价回落 yml 配置；里程/提成必须显式传单价（禁硬编码） */
    private BigDecimal resolveRate(int mode, BigDecimal rateValue) {
        if (rateValue == null) {
            if (mode == DriverSettlement.PAY_MODE_FIXED) {
                return tripFeePerTrip == null ? BigDecimal.ZERO : tripFeePerTrip;
            }
            throw new IllegalArgumentException("计酬单价必填（按里程=元/km，按提成=0~1比例）");
        }
        if (rateValue.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("计酬单价不能为负");
        }
        if (mode == DriverSettlement.PAY_MODE_COMMISSION && rateValue.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("提成比例不能超过 1（即 100%）");
        }
        return rateValue;
    }

    /** 仅里程/提成模式查询基数，固定模式不触发额外 SQL（兼容既有单测与调用） */
    private Map<Long, BigDecimal> basisValues(int mode, List<DriverJob> jobs) {
        List<Long> taskIds = jobs.stream().map(DriverJob::getTaskTransportId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (taskIds.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        String inClause = taskIds.stream().map(x -> "?").collect(Collectors.joining(","));
        Object[] params = taskIds.toArray();
        if (mode == DriverSettlement.PAY_MODE_MILEAGE) {
            // 线路里程：作业单 → 运输任务 → 车次 → 线路 distance(km)
            String sql = "SELECT t.id AS task_id, l.distance AS basis_value "
                    + "FROM work_task_transport t "
                    + "JOIN base_transport_trips tr ON tr.id = t.trips_id AND tr.deleted = 0 "
                    + "JOIN base_transport_line l ON l.id = tr.transport_line_id AND l.deleted = 0 "
                    + "WHERE t.deleted = 0 AND t.id IN (" + inClause + ")";
            return queryBasis(sql, params);
        }
        if (mode == DriverSettlement.PAY_MODE_COMMISSION) {
            // 订单运费合计：清单行关联 oms_order.amount（一趟多单汇总）
            String sql = "SELECT o.task_id AS task_id, SUM(ord.amount) AS basis_value "
                    + "FROM work_load_plan_order o "
                    + "JOIN oms_order ord ON ord.id = o.order_id AND ord.deleted = 0 "
                    + "WHERE o.deleted = 0 AND o.task_id IN (" + inClause + ") "
                    + "GROUP BY o.task_id";
            return queryBasis(sql, params);
        }
        return java.util.Collections.emptyMap();
    }

    private Map<Long, BigDecimal> queryBasis(String sql, Object[] params) {
        Map<Long, BigDecimal> result = new HashMap<>();
        try {
            jdbc().query(sql, rs -> {
                long taskId = rs.getLong("task_id");
                BigDecimal basis = rs.getBigDecimal("basis_value");
                if (basis != null) {
                    result.put(taskId, basis);
                }
            }, params);
        } catch (Exception e) {
            log.warn("[司机结算] 计酬基数查询失败，未命中趟次按 0 计酬: {}", e.getMessage());
        }
        return result;
    }

    private static BigDecimal basisOf(int mode, Long taskId, Map<Long, BigDecimal> basisByTask) {
        if (mode == DriverSettlement.PAY_MODE_FIXED) {
            return BigDecimal.ONE;
        }
        if (taskId == null) {
            return BigDecimal.ZERO;
        }
        return basisByTask.getOrDefault(taskId, BigDecimal.ZERO);
    }

    private static BigDecimal amountOf(int mode, BigDecimal basis, BigDecimal rate) {
        return basis.multiply(rate).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    @Override
    public List<Map<String, Object>> candidateDrivers(LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart == null || periodEnd == null) {
            throw new IllegalArgumentException("账期起止必填");
        }
        List<DriverJob> jobs = collectableJobs(null, periodStart, periodEnd);
        return jobs.stream().collect(Collectors.groupingBy(DriverJob::getDriverId, Collectors.counting()))
                .entrySet().stream()
                .map(e -> {
                    Map<String, Object> vo = new HashMap<>();
                    vo.put("driverId", e.getKey());
                    vo.put("tripCount", e.getValue().intValue());
                    return vo;
                })
                .collect(Collectors.toList());
    }

    @Override
    public Page<DriverSettlement> page(Integer page, Integer pageSize, String settleNo, Long driverId, Integer status,
                                       LocalDate periodStart, LocalDate periodEnd) {
        Page<DriverSettlement> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<DriverSettlement> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(settleNo != null && !settleNo.isBlank(), DriverSettlement::getSettleNo, settleNo)
                .eq(driverId != null, DriverSettlement::getDriverId, driverId)
                .eq(status != null, DriverSettlement::getStatus, status)
                // 账期重叠：结算单.period_start <= 筛选止 AND 结算单.period_end >= 筛选起
                .le(periodEnd != null, DriverSettlement::getPeriodStart, periodEnd)
                .ge(periodStart != null, DriverSettlement::getPeriodEnd, periodStart)
                .orderByDesc(DriverSettlement::getCreateTime);
        return baseMapper.selectPage(p, wrapper);
    }

    @Override
    public Map<String, Object> detail(Long id) {
        DriverSettlement settlement = baseMapper.selectById(id);
        if (settlement == null) {
            throw new IllegalArgumentException("结算单不存在: " + id);
        }
        Map<String, Object> vo = new HashMap<>();
        vo.put("settlement", settlement);
        vo.put("details", listDetails(id));
        return vo;
    }

    @Override
    public boolean audit(Long id, String auditRemark, Long operatorId) {
        LambdaUpdateWrapper<DriverSettlement> uw = new LambdaUpdateWrapper<DriverSettlement>()
                .eq(DriverSettlement::getId, id)
                .eq(DriverSettlement::getStatus, DriverSettlement.STATUS_PENDING)
                .set(DriverSettlement::getStatus, DriverSettlement.STATUS_AUDITED)
                .set(DriverSettlement::getAuditRemark, auditRemark)
                .set(DriverSettlement::getUpdateBy, operatorId)
                .set(DriverSettlement::getUpdateTime, LocalDateTime.now());
        boolean ok = baseMapper.update(null, uw) > 0;
        if (ok) {
            log.info("[司机结算] 审核通过: id={}, operator={}", id, operatorId);
        }
        return ok;
    }

    @Override
    public boolean pay(Long id, Long operatorId) {
        LambdaUpdateWrapper<DriverSettlement> uw = new LambdaUpdateWrapper<DriverSettlement>()
                .eq(DriverSettlement::getId, id)
                .eq(DriverSettlement::getStatus, DriverSettlement.STATUS_AUDITED)
                .set(DriverSettlement::getStatus, DriverSettlement.STATUS_PAID)
                .set(DriverSettlement::getPaidTime, LocalDateTime.now())
                .set(DriverSettlement::getUpdateBy, operatorId)
                .set(DriverSettlement::getUpdateTime, LocalDateTime.now());
        boolean ok = baseMapper.update(null, uw) > 0;
        if (ok) {
            log.info("[司机结算] 发放登记: id={}, operator={}", id, operatorId);
        }
        return ok;
    }

    @Override
    public List<DriverSettlementDetail> listDetails(Long settlementId) {
        return detailMapper.selectList(new LambdaQueryWrapper<DriverSettlementDetail>()
                .eq(DriverSettlementDetail::getSettlementId, settlementId)
                .orderByAsc(DriverSettlementDetail::getId));
    }

    /**
     * 归集可结算趟次：status=4 + actualArrivalTime∈period + 未被任何未删结算单引用；
     * driverIds 为 null 时查全部司机。
     */
    private List<DriverJob> collectableJobs(List<Long> driverIds, LocalDate periodStart, LocalDate periodEnd) {
        LambdaQueryWrapper<DriverJob> wrapper = new LambdaQueryWrapper<DriverJob>()
                .eq(DriverJob::getStatus, JOB_STATUS_FINISHED)
                .ge(DriverJob::getActualArrivalTime, periodStart.atStartOfDay())
                .le(DriverJob::getActualArrivalTime, periodEnd.atTime(23, 59, 59));
        if (driverIds != null && !driverIds.isEmpty()) {
            wrapper.in(DriverJob::getDriverId, driverIds);
        }
        List<DriverJob> jobs = driverJobMapper.selectList(wrapper);
        if (jobs.isEmpty()) {
            return jobs;
        }
        // 排除已被未删结算单引用的作业单（uk(settlement_id,driver_job_id) 兜底）
        List<Long> jobIds = jobs.stream().map(DriverJob::getId).collect(Collectors.toList());
        Set<Long> used = detailMapper.selectList(new LambdaQueryWrapper<DriverSettlementDetail>()
                        .in(DriverSettlementDetail::getDriverJobId, jobIds))
                .stream().map(DriverSettlementDetail::getDriverJobId).collect(Collectors.toSet());
        return jobs.stream().filter(j -> !used.contains(j.getId())).collect(Collectors.toList());
    }

    /**
     * 结算单号：DJS+yyyyMMdd+当日序号。
     * 序号改由 work_biz_seq 原子取号，替代「按前缀计数+1」——后者并发建单必撞 uk_settle_no，整单回滚成 500。
     */
    private String nextSettleNo(LocalDateTime now) {
        String date = now.format(NO_DATE);
        long seq = nextBizSeq("SETTLE_NO", date);
        return "DJS" + date + String.format("%03d", seq);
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

    private BigDecimal nonNegative(BigDecimal v, String label) {
        if (v == null) {
            return BigDecimal.ZERO;
        }
        if (v.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(label + "不能为负");
        }
        return v;
    }
}
