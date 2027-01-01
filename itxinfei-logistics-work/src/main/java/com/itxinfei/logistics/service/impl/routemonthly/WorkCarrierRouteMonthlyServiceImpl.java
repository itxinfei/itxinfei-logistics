package com.itxinfei.logistics.service.impl.routemonthly;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthly;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthlyBill;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthlyBillDetail;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.routemonthly.WorkCarrierRouteMonthlyBillDetailMapper;
import com.itxinfei.logistics.mapper.routemonthly.WorkCarrierRouteMonthlyBillMapper;
import com.itxinfei.logistics.mapper.routemonthly.WorkCarrierRouteMonthlyMapper;
import com.itxinfei.logistics.service.routemonthly.IWorkCarrierRouteMonthlyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 承运商固定路线包月服务实现（FTL-02）。
 *
 * <p>口径（无独立需求文档，按代码现状 + 行业通行做法推导）：
 * <ul>
 *   <li>协议 = 承运商 × 固定线路（× 可选车次）× 包月周期，按<b>月</b>收固定包干费；</li>
 *   <li>含趟次 {@code includedTrips} 为空=不限趟，不产生超趟费；非空时超出部分按
 *       {@code excessUnitPrice} 加收，超趟数 = max(0, 本期趟次 − 含趟次)；</li>
 *   <li>趟次口径：{@code work_load_plan} 同一承运商 + 同一线路、状态「已封签(4)/已卸车(5)」、
 *       计划发车时间落在计费月内；未发车(1~3)与已取消(6) 不计；一趟只能被结算一次
 *       （明细表 uk(tenant_id, load_plan_id) 兜底）；</li>
 *   <li>计费区间 = 计费月 ∩ 协议周期；无交集不开单；同协议同月唯一，作废后才可重建；</li>
 *   <li>作废核销单会物理删除本单明细，把趟次释放回重新归集。</li>
 * </ul>
 *
 * <p>金额一律按分 {@code scale=2, HALF_UP} 收口，展示文案用 {@code toPlainString()}，
 * 避免出现科学计数（{@code 6E+3}）这类历史坑。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkCarrierRouteMonthlyServiceImpl implements IWorkCarrierRouteMonthlyService {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");
    /** 取号用的 biz_type */
    private static final String BIZ_TYPE_BILL_NO = "ROUTE_MONTHLY_BILL";

    private final WorkCarrierRouteMonthlyMapper monthlyMapper;
    private final WorkCarrierRouteMonthlyBillMapper billMapper;
    private final WorkCarrierRouteMonthlyBillDetailMapper detailMapper;
    private final WorkLoadPlanMapper planMapper;

    /**
     * 名称快照查询（承运商 / 线路 / 车次）走同一库 JOIN 等价查询；注入不到 DataSource 时降级为空，
     * 页面仍按 ID 与用户录入的名称展示，不影响出账。
     */
    @Autowired(required = false)
    private DataSource dataSource;

    // ==================== 协议 ====================

    @Override
    public Page<WorkCarrierRouteMonthly> pageMonthly(Integer page, Integer pageSize, Long carrierId,
                                                     Long transportLineId, Integer status, String keyword) {
        Page<WorkCarrierRouteMonthly> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<WorkCarrierRouteMonthly> w = new LambdaQueryWrapper<>();
        w.eq(carrierId != null, WorkCarrierRouteMonthly::getCarrierId, carrierId)
                .eq(transportLineId != null, WorkCarrierRouteMonthly::getTransportLineId, transportLineId)
                .eq(status != null, WorkCarrierRouteMonthly::getStatus, status)
                .and(StringUtils.isNotBlank(keyword), q -> q
                        .like(WorkCarrierRouteMonthly::getCarrierName, keyword)
                        .or().like(WorkCarrierRouteMonthly::getTransportLineName, keyword)
                        .or().like(WorkCarrierRouteMonthly::getTripsName, keyword)
                        .or().like(WorkCarrierRouteMonthly::getRemark, keyword))
                .orderByDesc(WorkCarrierRouteMonthly::getStatus)
                .orderByDesc(WorkCarrierRouteMonthly::getPeriodStart)
                .orderByDesc(WorkCarrierRouteMonthly::getId);
        return monthlyMapper.selectPage(p, w);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkCarrierRouteMonthly saveMonthly(WorkCarrierRouteMonthly form, Long operator) {
        validateMonthly(form);
        boolean create = form.getId() == null;
        WorkCarrierRouteMonthly exists = null;
        if (create) {
            if (form.getCarrierId() == null) {
                throw new IllegalArgumentException("请选择承运商");
            }
            if (form.getTransportLineId() == null) {
                throw new IllegalArgumentException("请选择固定线路");
            }
        } else {
            exists = monthlyMapper.selectById(form.getId());
            if (exists == null) {
                throw new IllegalArgumentException("包月协议不存在：" + form.getId());
            }
            if (exists.getStatus() != null && exists.getStatus() == WorkCarrierRouteMonthly.STATUS_TERMINATED) {
                throw new IllegalArgumentException("已终止的包月协议不允许修改");
            }
            if (form.getCarrierId() != null && !Objects.equals(form.getCarrierId(), exists.getCarrierId())) {
                throw new IllegalArgumentException("协议所属承运商不允许修改");
            }
            if (form.getTransportLineId() != null
                    && !Objects.equals(form.getTransportLineId(), exists.getTransportLineId())) {
                throw new IllegalArgumentException("协议固定线路不允许修改，请终止后新建");
            }
            form.setCarrierId(exists.getCarrierId());
            form.setTransportLineId(exists.getTransportLineId());
        }
        fillNames(form);
        checkOverlap(form);
        LocalDateTime now = LocalDateTime.now();
        if (create) {
            form.setStatus(WorkCarrierRouteMonthly.STATUS_ACTIVE);
            form.setTerminateReason(null);
            form.setTerminateTime(null);
            form.setCreateBy(operator);
            form.setCreateTime(now);
            form.setUpdateBy(operator);
            form.setUpdateTime(now);
            monthlyMapper.insert(form);
        } else {
            form.setStatus(exists.getStatus());
            form.setTerminateReason(exists.getTerminateReason());
            form.setTerminateTime(exists.getTerminateTime());
            form.setCreateBy(exists.getCreateBy());
            form.setCreateTime(exists.getCreateTime());
            form.setUpdateBy(operator);
            form.setUpdateTime(now);
            monthlyMapper.updateById(form);
        }
        log.info("[包月协议] 保存成功: id={}, carrier={}, line={}, period={}~{}, monthly={}",
                form.getId(), form.getCarrierId(), form.getTransportLineId(),
                form.getPeriodStart(), form.getPeriodEnd(), plain(form.getMonthlyAmount()));
        return monthlyMapper.selectById(form.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean terminateMonthly(Long id, String reason, Long operator) {
        if (StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException("终止原因不能为空");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > WorkCarrierRouteMonthly.MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("终止原因不能超过 " + WorkCarrierRouteMonthly.MAX_REASON_LENGTH + " 个字");
        }
        WorkCarrierRouteMonthly monthly = monthlyMapper.selectById(id);
        if (monthly == null) {
            throw new IllegalArgumentException("包月协议不存在：" + id);
        }
        if (monthly.getStatus() == null || monthly.getStatus() != WorkCarrierRouteMonthly.STATUS_ACTIVE) {
            throw new IllegalArgumentException("协议已终止，不能重复终止");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean ok = monthlyMapper.update(null, new LambdaUpdateWrapper<WorkCarrierRouteMonthly>()
                .eq(WorkCarrierRouteMonthly::getId, id)
                .eq(WorkCarrierRouteMonthly::getStatus, WorkCarrierRouteMonthly.STATUS_ACTIVE)
                .set(WorkCarrierRouteMonthly::getStatus, WorkCarrierRouteMonthly.STATUS_TERMINATED)
                .set(WorkCarrierRouteMonthly::getTerminateReason, trimmed)
                .set(WorkCarrierRouteMonthly::getTerminateTime, now)
                .set(WorkCarrierRouteMonthly::getUpdateBy, operator)
                .set(WorkCarrierRouteMonthly::getUpdateTime, now)) > 0;
        if (ok) {
            log.info("[包月协议] 终止: id={}, reason={}, operator={}", id, trimmed, operator);
        }
        return ok;
    }

    // ==================== 核销 ====================

    @Override
    public Map<String, Object> previewBill(Long monthlyId, String billingMonth) {
        WorkCarrierRouteMonthly monthly = requireMonthly(monthlyId);
        Rollup rollup = compute(monthly, billingMonth);
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("monthlyId", monthly.getId());
        vo.put("carrierId", monthly.getCarrierId());
        vo.put("carrierName", label(monthly.getCarrierName(), "承运商 " + monthly.getCarrierId()));
        vo.put("transportLineId", monthly.getTransportLineId());
        vo.put("transportLineName", label(monthly.getTransportLineName(), "线路 " + monthly.getTransportLineId()));
        vo.put("tripsId", monthly.getTripsId());
        vo.put("tripsName", monthly.getTripsName());
        vo.put("billingMonth", rollup.billingMonth);
        vo.put("billingStart", rollup.billingStart);
        vo.put("billingEnd", rollup.billingEnd);
        vo.put("monthlyAmount", plain(rollup.monthlyAmount));
        vo.put("includedTrips", rollup.includedTrips);
        vo.put("excessUnitPrice", plain(rollup.excessUnitPrice));
        vo.put("tripCount", rollup.tripCount);
        vo.put("excessTrips", rollup.excessTrips);
        vo.put("excessAmount", plain(rollup.excessAmount));
        vo.put("totalAmount", plain(rollup.totalAmount));
        vo.put("settledExcludedCount", rollup.settledExcludedCount);
        vo.put("trips", rollup.tripRows);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkCarrierRouteMonthlyBill generateBill(Long monthlyId, String billingMonth, Long operator) {
        WorkCarrierRouteMonthly monthly = requireMonthly(monthlyId);
        // 同协议同月出账串行化：先对协议行加悲观锁再判重，避免并发下同一计费月出两张单。
        // 作废单按审计要求保留（status=3），重算时生成新单号，因此 bill 表不对 (monthly_id, billing_month) 建唯一键，
        // 唯一性由「锁 + 非作废判重」保证；bill_no 与明细 (tenant_id, load_plan_id) 仍是库级唯一兜底。
        WorkCarrierRouteMonthly locked = monthlyMapper.selectOne(
                new LambdaQueryWrapper<WorkCarrierRouteMonthly>()
                        .eq(WorkCarrierRouteMonthly::getId, monthlyId)
                        .last("FOR UPDATE"));
        if (locked != null) {
            monthly = locked;
        }
        if (monthly.getStatus() != null && monthly.getStatus() == WorkCarrierRouteMonthly.STATUS_TERMINATED) {
            throw new IllegalArgumentException("包月协议已终止，不能再生成核销单，仅可查询历史核销单");
        }
        YearMonth month = parseMonth(billingMonth);
        String normalized = month.format(MONTH_FMT);
        WorkCarrierRouteMonthlyBill exists = billMapper.selectOne(
                new LambdaQueryWrapper<WorkCarrierRouteMonthlyBill>()
                        .eq(WorkCarrierRouteMonthlyBill::getMonthlyId, monthlyId)
                        .eq(WorkCarrierRouteMonthlyBill::getBillingMonth, normalized)
                        .ne(WorkCarrierRouteMonthlyBill::getStatus, WorkCarrierRouteMonthlyBill.STATUS_VOID)
                        .last("LIMIT 1"));
        if (exists != null) {
            throw new IllegalArgumentException("该计费月已出核销单：" + exists.getBillNo()
                    + (exists.getStatus() == WorkCarrierRouteMonthlyBill.STATUS_SETTLED
                    ? "（已结算）" : "，如需重算请先作废原单"));
        }
        Rollup rollup = compute(monthly, normalized);
        LocalDateTime now = LocalDateTime.now();
        WorkCarrierRouteMonthlyBill bill = new WorkCarrierRouteMonthlyBill();
        bill.setBillNo(nextBillNo(normalized, monthlyId));
        bill.setMonthlyId(monthly.getId());
        bill.setCarrierId(monthly.getCarrierId());
        bill.setCarrierName(monthly.getCarrierName());
        bill.setTransportLineId(monthly.getTransportLineId());
        bill.setTransportLineName(monthly.getTransportLineName());
        bill.setBillingMonth(normalized);
        bill.setBillingStart(rollup.billingStart);
        bill.setBillingEnd(rollup.billingEnd);
        bill.setMonthlyAmount(rollup.monthlyAmount);
        bill.setIncludedTrips(rollup.includedTrips);
        bill.setExcessUnitPrice(rollup.excessUnitPrice);
        bill.setTripCount(rollup.tripCount);
        bill.setExcessTrips(rollup.excessTrips);
        bill.setExcessAmount(rollup.excessAmount);
        bill.setTotalAmount(rollup.totalAmount);
        bill.setStatus(WorkCarrierRouteMonthlyBill.STATUS_PENDING);
        bill.setRemark(monthly.getRemark());
        bill.setCreateBy(operator);
        bill.setCreateTime(now);
        bill.setUpdateBy(operator);
        bill.setUpdateTime(now);
        try {
            billMapper.insert(bill);
        } catch (DuplicateKeyException e) {
            log.info("[包月核销] 并发出账撞唯一键: monthlyId={}, month={}", monthlyId, normalized);
            throw new IllegalArgumentException("该计费月已出核销单，请刷新后重试");
        }
        List<WorkCarrierRouteMonthlyBillDetail> details = new ArrayList<>(rollup.tripRows.size());
        int seq = 1;
        for (Map<String, Object> row : rollup.tripRows) {
            WorkCarrierRouteMonthlyBillDetail d = new WorkCarrierRouteMonthlyBillDetail();
            d.setBillId(bill.getId());
            d.setLoadPlanId((Long) row.get("loadPlanId"));
            d.setPlanNo((String) row.get("planNo"));
            d.setTruckId((Long) row.get("truckId"));
            d.setDepartTime((LocalDateTime) row.get("departTime"));
            d.setTripSeq(seq++);
            d.setExcessFlag((Integer) row.get("excessFlag"));
            d.setAmount(new BigDecimal(row.get("amount").toString()));
            d.setCreateTime(now);
            details.add(d);
        }
        for (WorkCarrierRouteMonthlyBillDetail d : details) {
            try {
                detailMapper.insert(d);
            } catch (DuplicateKeyException e) {
                log.info("[包月核销] 趟次已被其他单结算: billNo={}, loadPlanId={}",
                        bill.getBillNo(), d.getLoadPlanId());
                throw new IllegalArgumentException("趟次「" + d.getPlanNo() + "」已被其他核销单结算，请重新试算");
            }
        }
        log.info("[包月核销] 出账成功: billNo={}, monthlyId={}, month={}, trips={}, excess={}, total={}",
                bill.getBillNo(), monthlyId, normalized, rollup.tripCount, rollup.excessTrips,
                plain(rollup.totalAmount));
        return billMapper.selectById(bill.getId());
    }

    @Override
    public Page<WorkCarrierRouteMonthlyBill> pageBill(Integer page, Integer pageSize, Long monthlyId,
                                                      Long carrierId, String billingMonth, Integer status) {
        Page<WorkCarrierRouteMonthlyBill> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<WorkCarrierRouteMonthlyBill> w = new LambdaQueryWrapper<>();
        w.eq(monthlyId != null, WorkCarrierRouteMonthlyBill::getMonthlyId, monthlyId)
                .eq(carrierId != null, WorkCarrierRouteMonthlyBill::getCarrierId, carrierId)
                .eq(StringUtils.isNotBlank(billingMonth), WorkCarrierRouteMonthlyBill::getBillingMonth, billingMonth)
                .eq(status != null, WorkCarrierRouteMonthlyBill::getStatus, status)
                .orderByDesc(WorkCarrierRouteMonthlyBill::getBillingMonth)
                .orderByDesc(WorkCarrierRouteMonthlyBill::getId);
        return billMapper.selectPage(p, w);
    }

    @Override
    public Map<String, Object> billDetail(Long billId) {
        WorkCarrierRouteMonthlyBill bill = billMapper.selectById(billId);
        if (bill == null) {
            throw new IllegalArgumentException("核销单不存在：" + billId);
        }
        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        vo.put("details", detailMapper.selectList(new LambdaQueryWrapper<WorkCarrierRouteMonthlyBillDetail>()
                .eq(WorkCarrierRouteMonthlyBillDetail::getBillId, billId)
                .orderByAsc(WorkCarrierRouteMonthlyBillDetail::getTripSeq)));
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirmBill(Long billId, Long operator) {
        LocalDateTime now = LocalDateTime.now();
        boolean ok = billMapper.update(null, new LambdaUpdateWrapper<WorkCarrierRouteMonthlyBill>()
                .eq(WorkCarrierRouteMonthlyBill::getId, billId)
                .eq(WorkCarrierRouteMonthlyBill::getStatus, WorkCarrierRouteMonthlyBill.STATUS_PENDING)
                .set(WorkCarrierRouteMonthlyBill::getStatus, WorkCarrierRouteMonthlyBill.STATUS_CONFIRMED)
                .set(WorkCarrierRouteMonthlyBill::getConfirmBy, operator)
                .set(WorkCarrierRouteMonthlyBill::getConfirmTime, now)
                .set(WorkCarrierRouteMonthlyBill::getUpdateBy, operator)
                .set(WorkCarrierRouteMonthlyBill::getUpdateTime, now)) > 0;
        if (!ok) {
            throw new IllegalArgumentException("只有待确认的核销单可以确认（或单据不存在）");
        }
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean settleBill(Long billId, Long operator) {
        LocalDateTime now = LocalDateTime.now();
        boolean ok = billMapper.update(null, new LambdaUpdateWrapper<WorkCarrierRouteMonthlyBill>()
                .eq(WorkCarrierRouteMonthlyBill::getId, billId)
                .eq(WorkCarrierRouteMonthlyBill::getStatus, WorkCarrierRouteMonthlyBill.STATUS_CONFIRMED)
                .set(WorkCarrierRouteMonthlyBill::getStatus, WorkCarrierRouteMonthlyBill.STATUS_SETTLED)
                .set(WorkCarrierRouteMonthlyBill::getSettleTime, now)
                .set(WorkCarrierRouteMonthlyBill::getUpdateBy, operator)
                .set(WorkCarrierRouteMonthlyBill::getUpdateTime, now)) > 0;
        if (!ok) {
            throw new IllegalArgumentException("只有已确认的核销单可以登记结算（或单据不存在）");
        }
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean voidBill(Long billId, String reason, Long operator) {
        if (StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException("作废原因不能为空");
        }
        WorkCarrierRouteMonthlyBill bill = billMapper.selectById(billId);
        if (bill == null) {
            throw new IllegalArgumentException("核销单不存在：" + billId);
        }
        if (bill.getStatus() != null && bill.getStatus() == WorkCarrierRouteMonthlyBill.STATUS_SETTLED) {
            throw new IllegalArgumentException("已结算的核销单不允许作废");
        }
        if (bill.getStatus() != null && bill.getStatus() == WorkCarrierRouteMonthlyBill.STATUS_VOID) {
            throw new IllegalArgumentException("核销单已作废");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean ok = billMapper.update(null, new LambdaUpdateWrapper<WorkCarrierRouteMonthlyBill>()
                .eq(WorkCarrierRouteMonthlyBill::getId, billId)
                .in(WorkCarrierRouteMonthlyBill::getStatus,
                        WorkCarrierRouteMonthlyBill.STATUS_PENDING, WorkCarrierRouteMonthlyBill.STATUS_CONFIRMED)
                .set(WorkCarrierRouteMonthlyBill::getStatus, WorkCarrierRouteMonthlyBill.STATUS_VOID)
                .set(WorkCarrierRouteMonthlyBill::getVoidBy, operator)
                .set(WorkCarrierRouteMonthlyBill::getVoidTime, now)
                .set(WorkCarrierRouteMonthlyBill::getVoidReason, reason.trim())
                .set(WorkCarrierRouteMonthlyBill::getUpdateBy, operator)
                .set(WorkCarrierRouteMonthlyBill::getUpdateTime, now)) > 0;
        if (!ok) {
            throw new IllegalArgumentException("核销单当前状态不允许作废，请刷新");
        }
        // 作废即释放趟次：物理删除明细，让 uk(tenant_id, load_plan_id) 不再占用这些趟次
        detailMapper.delete(new LambdaQueryWrapper<WorkCarrierRouteMonthlyBillDetail>()
                .eq(WorkCarrierRouteMonthlyBillDetail::getBillId, billId));
        log.info("[包月核销] 作废: billNo={}, reason={}, operator={}", bill.getBillNo(), reason, operator);
        return true;
    }

    // ==================== 内部计算 ====================

    /** 一次核销计算的完整快照（试算与落库共用同一套算路） */
    private static final class Rollup {
        String billingMonth;
        LocalDate billingStart;
        LocalDate billingEnd;
        BigDecimal monthlyAmount;
        Integer includedTrips;
        BigDecimal excessUnitPrice;
        int tripCount;
        int excessTrips;
        BigDecimal excessAmount;
        BigDecimal totalAmount;
        int settledExcludedCount;
        List<Map<String, Object>> tripRows = new ArrayList<>();
    }

    private Rollup compute(WorkCarrierRouteMonthly monthly, String billingMonth) {
        YearMonth month = parseMonth(billingMonth);
        LocalDate start = month.atDay(1);
        LocalDate end = month.atEndOfMonth();
        if (monthly.getPeriodStart() != null && monthly.getPeriodStart().isAfter(start)) {
            start = monthly.getPeriodStart();
        }
        if (monthly.getPeriodEnd() != null && monthly.getPeriodEnd().isBefore(end)) {
            end = monthly.getPeriodEnd();
        }
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("计费月 " + month.format(MONTH_FMT)
                    + " 不在协议的包月周期（" + monthly.getPeriodStart() + " 至 " + monthly.getPeriodEnd() + "）内");
        }
        List<WorkLoadPlan> all = queryPlans(monthly, start, end);
        List<Long> planIds = all.stream().map(WorkLoadPlan::getId).collect(Collectors.toList());
        Set<Long> settled = planIds.isEmpty() ? Set.of() : detailMapper.selectList(
                        new LambdaQueryWrapper<WorkCarrierRouteMonthlyBillDetail>()
                                .in(WorkCarrierRouteMonthlyBillDetail::getLoadPlanId, planIds))
                .stream().map(WorkCarrierRouteMonthlyBillDetail::getLoadPlanId).collect(Collectors.toSet());
        List<WorkLoadPlan> trips = all.stream().filter(p -> !settled.contains(p.getId()))
                .collect(Collectors.toList());

        Rollup r = new Rollup();
        r.billingMonth = month.format(MONTH_FMT);
        r.billingStart = start;
        r.billingEnd = end;
        r.monthlyAmount = scale2(monthly.getMonthlyAmount());
        r.includedTrips = monthly.getIncludedTrips();
        r.excessUnitPrice = monthly.getExcessUnitPrice() == null ? BigDecimal.ZERO.setScale(2)
                : scale2(monthly.getExcessUnitPrice());
        r.tripCount = trips.size();
        r.settledExcludedCount = all.size() - trips.size();
        int included = r.includedTrips == null ? Integer.MAX_VALUE : r.includedTrips;
        int excess = Math.max(0, r.tripCount - included);
        r.excessTrips = r.includedTrips == null ? 0 : excess;
        r.excessAmount = scale2(r.excessUnitPrice.multiply(BigDecimal.valueOf(r.excessTrips)));
        r.totalAmount = scale2(r.monthlyAmount.add(r.excessAmount));

        int seq = 0;
        for (WorkLoadPlan plan : trips) {
            seq++;
            boolean isExcess = seq > included;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("loadPlanId", plan.getId());
            row.put("planNo", plan.getPlanNo());
            row.put("truckId", plan.getTruckId());
            row.put("departTime", plan.getPlanDepartureTime());
            row.put("tripSeq", seq);
            row.put("excessFlag", isExcess
                    ? WorkCarrierRouteMonthlyBillDetail.EXCESS : WorkCarrierRouteMonthlyBillDetail.NOT_EXCESS);
            row.put("amount", isExcess ? r.excessUnitPrice.toPlainString() : "0.00");
            r.tripRows.add(row);
        }
        return r;
    }

    /**
     * 归集候选趟次：同承运商同线路、已封签/已卸车、计划发车时间落在区间内；
     * 协议限定车次时再按车次过滤。按发车时间升序决定「含趟内 / 超趟」的划分顺序。
     */
    private List<WorkLoadPlan> queryPlans(WorkCarrierRouteMonthly monthly, LocalDate start, LocalDate end) {
        LambdaQueryWrapper<WorkLoadPlan> w = new LambdaQueryWrapper<WorkLoadPlan>()
                .eq(WorkLoadPlan::getCarrierId, monthly.getCarrierId())
                .eq(WorkLoadPlan::getTransportLineId, monthly.getTransportLineId())
                .in(WorkLoadPlan::getStatus, WorkLoadPlan.STATUS_SEALED, WorkLoadPlan.STATUS_UNLOADED)
                .ge(WorkLoadPlan::getPlanDepartureTime, start.atStartOfDay())
                .le(WorkLoadPlan::getPlanDepartureTime, end.atTime(23, 59, 59))
                .orderByAsc(WorkLoadPlan::getPlanDepartureTime)
                .orderByAsc(WorkLoadPlan::getId);
        if (monthly.getTripsId() != null) {
            w.eq(WorkLoadPlan::getTripsId, monthly.getTripsId());
        }
        return planMapper.selectList(w);
    }

    private WorkCarrierRouteMonthly requireMonthly(Long monthlyId) {
        if (monthlyId == null) {
            throw new IllegalArgumentException("请选择包月协议");
        }
        WorkCarrierRouteMonthly monthly = monthlyMapper.selectById(monthlyId);
        if (monthly == null) {
            throw new IllegalArgumentException("包月协议不存在：" + monthlyId);
        }
        return monthly;
    }

    private static YearMonth parseMonth(String billingMonth) {
        if (StringUtils.isBlank(billingMonth)) {
            throw new IllegalArgumentException("请选择计费月（yyyy-MM）");
        }
        try {
            return YearMonth.parse(billingMonth.trim(), MONTH_FMT);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("计费月格式应为 yyyy-MM，例如 2027-01");
        }
    }

    /** 协议表单校验（纯函数，便于单测） */
    static void validateMonthly(WorkCarrierRouteMonthly form) {
        if (form == null) {
            throw new IllegalArgumentException("包月协议不能为空");
        }
        if (form.getPeriodStart() == null || form.getPeriodEnd() == null) {
            throw new IllegalArgumentException("包月起始日与截止日不能为空");
        }
        if (form.getPeriodEnd().isBefore(form.getPeriodStart())) {
            throw new IllegalArgumentException("包月截止日不能早于起始日");
        }
        if (form.getMonthlyAmount() == null) {
            throw new IllegalArgumentException("月包干金额不能为空");
        }
        if (form.getMonthlyAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("月包干金额不能为负数");
        }
        if (form.getIncludedTrips() != null && form.getIncludedTrips() <= 0) {
            throw new IllegalArgumentException("含趟次须大于 0；不限趟请留空");
        }
        if (form.getIncludedTrips() != null) {
            if (form.getExcessUnitPrice() == null) {
                throw new IllegalArgumentException("设置了含趟次就必须填超趟单价");
            }
            if (form.getExcessUnitPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("超趟单价不能为负数");
            }
        } else if (form.getExcessUnitPrice() != null
                && form.getExcessUnitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("超趟单价不能为负数");
        }
        if (form.getSettleDay() != null && (form.getSettleDay() < 1 || form.getSettleDay() > 28)) {
            throw new IllegalArgumentException("出账日须在 1-28 之间");
        }
        if (StringUtils.isNotBlank(form.getRemark()) && form.getRemark().trim().length() > 255) {
            throw new IllegalArgumentException("备注不能超过 255 个字");
        }
    }

    /** 同承运商同线路（同车次）生效协议周期不得重叠 */
    private void checkOverlap(WorkCarrierRouteMonthly form) {
        List<WorkCarrierRouteMonthly> actives = monthlyMapper.selectList(
                new LambdaQueryWrapper<WorkCarrierRouteMonthly>()
                        .eq(WorkCarrierRouteMonthly::getCarrierId, form.getCarrierId())
                        .eq(WorkCarrierRouteMonthly::getTransportLineId, form.getTransportLineId())
                        .eq(WorkCarrierRouteMonthly::getStatus, WorkCarrierRouteMonthly.STATUS_ACTIVE)
                        .ne(form.getId() != null, WorkCarrierRouteMonthly::getId, form.getId()));
        for (WorkCarrierRouteMonthly o : actives) {
            if (!Objects.equals(o.getTripsId(), form.getTripsId())) {
                continue;
            }
            if (!o.getPeriodEnd().isBefore(form.getPeriodStart())
                    && !form.getPeriodEnd().isBefore(o.getPeriodStart())) {
                throw new IllegalArgumentException("同一承运商该线路（车次）已有生效包月协议「#"
                        + o.getId() + "」（" + o.getPeriodStart() + " 至 " + o.getPeriodEnd()
                        + "）周期重叠，请调整周期或先终止原协议");
            }
        }
    }

    /** 承运商 / 线路 / 车次名称快照：拿不到就留空，页面按 ID 兜底展示 */
    private void fillNames(WorkCarrierRouteMonthly form) {
        if (StringUtils.isBlank(form.getCarrierName()) && form.getCarrierId() != null) {
            form.setCarrierName(queryName("base_carrier", form.getCarrierId()));
        }
        if (StringUtils.isBlank(form.getTransportLineName()) && form.getTransportLineId() != null) {
            form.setTransportLineName(queryName("base_transport_line", form.getTransportLineId()));
        }
        if (StringUtils.isBlank(form.getTripsName()) && form.getTripsId() != null) {
            form.setTripsName(queryName("base_transport_trips", form.getTripsId()));
        }
    }

    private String queryName(String table, Long id) {
        if (dataSource == null) {
            return null;
        }
        try {
            List<String> names = new JdbcTemplate(dataSource).queryForList(
                    "SELECT name FROM " + table + " WHERE id = ? AND deleted = 0", String.class, id);
            return names.isEmpty() ? null : names.get(0);
        } catch (Exception e) {
            log.warn("[包月协议] 名称快照查询失败: table={}, id={}, cause={}", table, id, e.getMessage());
            return null;
        }
    }

    /**
     * 核销单号：RTM + yyyyMM + 3 位序号。序号用 work_biz_seq 原子取号（同司机结算口径）；
     * 取号依赖数据库连接，单测/降级环境拿不到时退回协议 ID 末 3 位，保证试算可跑通。
     */
    private String nextBillNo(String billingMonth, Long monthlyId) {
        String month = billingMonth.replace("-", "");
        long seq;
        if (dataSource != null) {
            try {
                JdbcTemplate jdbc = new JdbcTemplate(dataSource);
                jdbc.update("INSERT INTO work_biz_seq(biz_type, seq_date, current_value) VALUES(?,?,1) "
                                + "ON DUPLICATE KEY UPDATE current_value = current_value + 1",
                        BIZ_TYPE_BILL_NO, month);
                Long v = jdbc.queryForObject(
                        "SELECT current_value FROM work_biz_seq WHERE biz_type=? AND seq_date=?",
                        Long.class, BIZ_TYPE_BILL_NO, month);
                seq = v == null ? 1L : v;
            } catch (Exception e) {
                log.warn("[包月核销] 单号取号失败，退回协议ID序号: month={}, cause={}", month, e.getMessage());
                seq = Math.abs(monthlyId == null ? 1L : monthlyId % 1000);
            }
        } else {
            seq = Math.abs(monthlyId == null ? 1L : monthlyId % 1000);
        }
        return WorkCarrierRouteMonthlyBill.BILL_NO_PREFIX + month + String.format("%03d", seq);
    }

    private static BigDecimal scale2(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    /** 金额文案：toPlainString 防科学计数（6E+3 历史坑） */
    private static String plain(BigDecimal v) {
        return scale2(v).toPlainString();
    }

    private static String label(String name, String fallback) {
        return StringUtils.isBlank(name) ? fallback : name;
    }

}
