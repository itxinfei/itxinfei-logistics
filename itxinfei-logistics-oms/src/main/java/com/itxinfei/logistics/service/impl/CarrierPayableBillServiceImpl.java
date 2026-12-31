package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CarrierPayable;
import com.itxinfei.logistics.entity.CarrierPayableBill;
import com.itxinfei.logistics.entity.CarrierPayableBillDiff;
import com.itxinfei.logistics.mapper.CarrierPayableBillDiffMapper;
import com.itxinfei.logistics.mapper.CarrierPayableBillMapper;
import com.itxinfei.logistics.mapper.CarrierPayableMapper;
import com.itxinfei.logistics.service.ICarrierPayableBillService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 承运商对账单实现（FEAT-015）
 *
 * <p>口径：账期按应付行 create_time 归属（运输任务交付月＝成本发生月），与 monthly-summary 一致；
 * 归集「已确认且未归集」的应付行并回写 bill_id，生成后新确认的行不再自动纳入（需另开账期的账单或走差异补录）。</p>
 */
@Slf4j
@Service
public class CarrierPayableBillServiceImpl extends ServiceImpl<CarrierPayableBillMapper, CarrierPayableBill>
        implements ICarrierPayableBillService {

    @Autowired
    private CustomIdGenerator idGenerator;

    @Autowired
    private CarrierPayableMapper payableMapper;

    @Autowired
    private CarrierPayableBillDiffMapper diffMapper;

    /**
     * 自身代理：批量出账需逐个调用带 {@code @Transactional} 的 {@link #generate}，
     * 类内自调用会绕过 Spring 代理导致事务失效；{@code @Lazy} 断开构造期循环依赖。
     */
    @Autowired
    @org.springframework.context.annotation.Lazy
    private ICarrierPayableBillService self;

    /** 允许的差异原因（与 CarrierPayableBillDiff.REASON_* 对应） */
    private static final Set<String> REASONS = Set.of(
            CarrierPayableBillDiff.REASON_PRICE_DIFF,
            CarrierPayableBillDiff.REASON_PAYABLE_MISSING,
            CarrierPayableBillDiff.REASON_CLAIM_OPEN,
            CarrierPayableBillDiff.REASON_OTHER);

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarrierPayableBill generate(Long carrierId, String periodMonth, Long operatorId) {
        if (carrierId == null) {
            log.warn("[对账单] 承运商为空，跳过生成");
            return null;
        }
        YearMonth ym = parseMonth(periodMonth);
        String period = ym.toString();

        // 前置闸口：同承运商同账期已有锁定对账单（已关账）则拒绝重新出账，避免绕过锁定口径
        Long lockedCount = countLocked(carrierId, period);
        if (lockedCount != null && lockedCount > 0) {
            log.warn("[对账单] 同承运商同账期存在已锁定对账单，拒绝生成: carrierId={}, period={}", carrierId, period);
            throw new XfException("该承运商该账期对账单已锁定（已关账），如需调整请先反锁", 400);
        }

        CarrierPayableBill existed = lambdaQuery()
                .eq(CarrierPayableBill::getCarrierId, carrierId)
                .eq(CarrierPayableBill::getPeriodMonth, period)
                .one();
        if (existed != null) {
            log.info("[对账单] 承运商[{}]账期[{}]已存在，幂等返回: billNo={}",
                    carrierId, period, existed.getBillNo());
            return existed;
        }

        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();
        List<CarrierPayable> items = payableMapper.selectList(new LambdaQueryWrapper<CarrierPayable>()
                .eq(CarrierPayable::getCarrierId, carrierId)
                .eq(CarrierPayable::getStatus, CarrierPayable.STATUS_CONFIRMED)
                .isNull(CarrierPayable::getBillId)
                .ge(CarrierPayable::getCreateTime, from)
                .lt(CarrierPayable::getCreateTime, to)
                .orderByAsc(CarrierPayable::getCreateTime));
        if (items.isEmpty()) {
            // 空账单进列表只会制造噪音：无已确认可归集的应付就不出单
            log.warn("[对账单] 承运商[{}]账期[{}]无可归集的已确认应付，不出单", carrierId, period);
            return null;
        }

        BigDecimal total = items.stream()
                .map(p -> p.getAmount() == null ? BigDecimal.ZERO : p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Long id = idGenerator.nextId(new CarrierPayableBill());
        LocalDateTime now = LocalDateTime.now();
        CarrierPayableBill bill = new CarrierPayableBill();
        bill.setId(id);
        bill.setBillNo("PB" + id);
        bill.setCarrierId(carrierId);
        bill.setPeriodMonth(period);
        bill.setTotalAmount(total);
        bill.setDiffAmount(BigDecimal.ZERO);
        bill.setStatus(CarrierPayableBill.STATUS_PENDING);
        bill.setCreateBy(operatorId);
        bill.setCreateTime(now);
        bill.setUpdateBy(operatorId);
        bill.setUpdateTime(now);
        try {
            baseMapper.insert(bill);
        } catch (DuplicateKeyException e) {
            log.info("[对账单] 承运商[{}]账期[{}]已由并发请求生成，幂等返回", carrierId, period);
            return lambdaQuery()
                    .eq(CarrierPayableBill::getCarrierId, carrierId)
                    .eq(CarrierPayableBill::getPeriodMonth, period)
                    .one();
        }

        // 回写 bill_id：把本单锁定的应付行标记为已归集，重复生成不再纳入
        CarrierPayable upd = new CarrierPayable();
        upd.setBillId(id);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        payableMapper.update(upd, new LambdaUpdateWrapper<CarrierPayable>()
                .in(CarrierPayable::getId, items.stream().map(CarrierPayable::getId).toList()));

        log.info("[对账单] 生成成功: billNo={}, 承运商={}, 账期={}, 归集{}行, 金额={}",
                bill.getBillNo(), carrierId, period, items.size(), total);
        return bill;
    }

    /**
     * 统计同承运商同账期的已锁定对账单数（抽为独立方法便于单测覆写；生产语义见 {@link #generate}）。
     */
    protected Long countLocked(Long carrierId, String period) {
        return lambdaQuery()
                .eq(CarrierPayableBill::getCarrierId, carrierId)
                .eq(CarrierPayableBill::getPeriodMonth, period)
                .eq(CarrierPayableBill::getLockStatus, CarrierPayableBill.LOCK_STATUS_LOCKED)
                .count();
    }

    /**
     * 按账期批量出账（自动化月结）。
     *
     * <p>承运商清单＝该账期内「有已确认且未归集应付行」的 carrier_id 去重（口径与 {@link #generate}
     * 的归集查询同源：STATUS_CONFIRMED + bill_id 为空 + create_time 落账期），
     * 本方法<b>不加</b>事务——单个承运商失败不回滚其余，结果逐条留痕返回。</p>
     */
    @Override
    public Map<String, Object> generateByPeriod(String periodStart, String periodEnd, Long operatorId) {
        YearMonth ym = YearMonth.from(java.time.LocalDate.parse(periodStart));
        if (!YearMonth.from(java.time.LocalDate.parse(periodEnd)).equals(ym)) {
            throw new IllegalArgumentException("账期起止须为同一自然月");
        }
        String period = ym.toString();
        long op = operatorId == null ? 0L : operatorId;

        List<Long> carrierIds = listSettleableCarrierIds(ym);

        int generated = 0;
        int skipped = 0;
        int failed = 0;
        List<String> billNos = new ArrayList<>();
        List<Map<String, Object>> failures = new ArrayList<>();
        for (Long carrierId : carrierIds) {
            try {
                CarrierPayableBill existed = findExistingBill(carrierId, period);
                if (existed != null) {
                    // 同承运商同账期已有未作废账单（幂等）
                    skipped++;
                    continue;
                }
                CarrierPayableBill bill = self.generate(carrierId, period, op);
                if (bill == null) {
                    skipped++;
                    continue;
                }
                generated++;
                billNos.add(bill.getBillNo());
            } catch (XfException e) {
                // 已锁定（已关账）等业务拒绝：计跳过，不视为故障
                skipped++;
                log.warn("[月结] 承运商{}跳过: {}", carrierId, e.getMessage());
            } catch (Exception e) {
                failed++;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("carrierId", carrierId);
                item.put("reason", e.getMessage());
                failures.add(item);
                log.error("[月结] 承运商{}出账失败", carrierId, e);
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("periodMonth", period);
        summary.put("scanned", carrierIds.size());
        summary.put("generated", generated);
        summary.put("skipped", skipped);
        summary.put("failed", failed);
        summary.put("billNos", billNos);
        summary.put("failures", failures);
        log.info("[月结] 应付批量出账完成: period={}, 扫描={}, 生成={}, 跳过={}, 失败={}",
                period, carrierIds.size(), generated, skipped, failed);
        return summary;
    }

    /**
     * 账期内「有已确认且未归集应付行」的承运商 id（去重排序）。
     *
     * <p>抽为独立 protected 方法便于单测覆写（生产语义与 {@link #generate} 的归集查询同源：
     * STATUS_CONFIRMED + bill_id 为空 + create_time 落账期）。</p>
     */
    protected List<Long> listSettleableCarrierIds(YearMonth ym) {
        List<CarrierPayable> payableRows = payableMapper.selectList(
                new LambdaQueryWrapper<CarrierPayable>()
                        .eq(CarrierPayable::getStatus, CarrierPayable.STATUS_CONFIRMED)
                        .isNull(CarrierPayable::getBillId)
                        .ge(CarrierPayable::getCreateTime, ym.atDay(1).atStartOfDay())
                        .le(CarrierPayable::getCreateTime, ym.atEndOfMonth().atTime(23, 59, 59)));
        return payableRows.stream()
                .map(CarrierPayable::getCarrierId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * 同承运商同账期的既有账单（含全部状态，口径与 {@link #generate} 的幂等检查一致）；无则 null。
     * 抽为独立 protected 方法便于单测覆写。
     */
    protected CarrierPayableBill findExistingBill(Long carrierId, String period) {
        return lambdaQuery()
                .eq(CarrierPayableBill::getCarrierId, carrierId)
                .eq(CarrierPayableBill::getPeriodMonth, period)
                .one();
    }

    @Override
    public IPage<CarrierPayableBill> page(Integer page, Integer pageSize, String billNo,
                                          Long carrierId, Integer status) {
        return lambdaQuery()
                .like(StringUtils.isNotBlank(billNo), CarrierPayableBill::getBillNo, billNo)
                .eq(carrierId != null, CarrierPayableBill::getCarrierId, carrierId)
                .eq(status != null, CarrierPayableBill::getStatus, status)
                .orderByDesc(CarrierPayableBill::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public Map<String, Object> detail(Long id) {
        CarrierPayableBill bill = baseMapper.selectById(id);
        if (bill == null) {
            return null;
        }
        List<CarrierPayable> items = payableMapper.selectList(new LambdaQueryWrapper<CarrierPayable>()
                .eq(CarrierPayable::getBillId, id)
                .orderByAsc(CarrierPayable::getCreateTime));
        List<CarrierPayableBillDiff> diffs = diffMapper.selectList(
                new LambdaQueryWrapper<CarrierPayableBillDiff>()
                        .eq(CarrierPayableBillDiff::getBillId, id)
                        .orderByAsc(CarrierPayableBillDiff::getCreateTime));
        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        vo.put("items", items);
        vo.put("diffs", diffs);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirm(Long id, Long operatorId, String remark) {
        CarrierPayableBill bill = baseMapper.selectById(id);
        if (bill == null || bill.getStatus() == null
                || bill.getStatus() != CarrierPayableBill.STATUS_PENDING) {
            log.warn("[对账单] 确认失败：不存在或状态非待确认: id={}, status={}",
                    id, bill == null ? null : bill.getStatus());
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        CarrierPayableBill upd = new CarrierPayableBill();
        upd.setId(id);
        upd.setStatus(CarrierPayableBill.STATUS_CONFIRMED);
        upd.setConfirmBy(operatorId);
        upd.setConfirmTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (StringUtils.isNotBlank(remark)) {
            upd.setRemark(remark);
        }
        baseMapper.updateById(upd);
        log.info("[对账单] 确认成功: id={}, billNo={}, 操作人={}", id, bill.getBillNo(), operatorId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean addDiff(Long billId, Long payableId, BigDecimal amount, String reason,
                           String remark, Long operatorId) {
        CarrierPayableBill bill = baseMapper.selectById(billId);
        if (bill == null || bill.getStatus() == null
                || bill.getStatus() != CarrierPayableBill.STATUS_PENDING) {
            log.warn("[对账单差异] 追加失败：账单不存在或状态非待确认: billId={}, status={}",
                    billId, bill == null ? null : bill.getStatus());
            return false;
        }
        assertNotLocked(bill);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            log.warn("[对账单差异] 追加失败：差异金额不能为 0: billId={}", billId);
            return false;
        }
        String normalizedReason = StringUtils.trimToEmpty(reason);
        if (!REASONS.contains(normalizedReason)) {
            log.warn("[对账单差异] 追加失败：原因不合法: billId={}, reason={}", billId, reason);
            return false;
        }
        Long diffId = idGenerator.nextId(new CarrierPayableBillDiff());
        LocalDateTime now = LocalDateTime.now();
        CarrierPayableBillDiff diff = new CarrierPayableBillDiff();
        diff.setId(diffId);
        diff.setBillId(billId);
        diff.setPayableId(payableId);
        diff.setAmount(amount);
        diff.setReason(normalizedReason);
        diff.setRemark(StringUtils.trimToNull(remark));
        diff.setCreateBy(operatorId);
        diff.setCreateTime(now);
        diffMapper.insert(diff);

        recalcAmount(billId, operatorId, now);
        log.info("[对账单差异] 追加成功: billId={}, diffId={}, 金额={}, 原因={}", billId, diffId, amount, normalizedReason);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeDiff(Long diffId, Long operatorId) {
        CarrierPayableBillDiff diff = diffMapper.selectById(diffId);
        if (diff == null) {
            log.warn("[对账单差异] 删除失败：差异行不存在: diffId={}", diffId);
            return false;
        }
        CarrierPayableBill bill = baseMapper.selectById(diff.getBillId());
        if (bill == null || bill.getStatus() == null
                || bill.getStatus() != CarrierPayableBill.STATUS_PENDING) {
            log.warn("[对账单差异] 删除失败：账单不存在或状态非待确认: billId={}", diff.getBillId());
            return false;
        }
        assertNotLocked(bill);
        diffMapper.deleteById(diffId);
        recalcAmount(diff.getBillId(), operatorId, LocalDateTime.now());
        log.info("[对账单差异] 删除成功: diffId={}, billId={}", diffId, diff.getBillId());
        return true;
    }

    /**
     * 月结闸口：锁定态对账单禁止差异行增删等写动作（《139》m3=freeze_all）。
     * 例外是反锁本身（{@link #unlock}）与只读查询。
     */
    private void assertNotLocked(CarrierPayableBill bill) {
        if (bill.getLockStatus() != null && bill.getLockStatus() == CarrierPayableBill.LOCK_STATUS_LOCKED) {
            log.warn("[对账单] 对账单已锁定，写动作被拒: billNo={}, id={}", bill.getBillNo(), bill.getId());
            throw new XfException("对账单已锁定，请先反锁", 400);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void lock(Long id, Long operatorId) {
        CarrierPayableBill bill = baseMapper.selectById(id);
        if (bill == null) {
            log.warn("[对账单] 锁定失败：对账单不存在: id={}", id);
            throw new XfException("对账单不存在", 404);
        }
        if (bill.getStatus() == null || bill.getStatus() != CarrierPayableBill.STATUS_CONFIRMED) {
            log.warn("[对账单] 锁定失败：仅已确认对账单可锁定: id={}, status={}", id, bill.getStatus());
            throw new XfException("仅已确认对账单可锁定", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        boolean updated = lockByCas(id, operatorId, now);
        if (!updated) {
            log.warn("[对账单] 锁定失败：CAS 未命中（并发或已锁定）: id={}, lockStatus={}",
                    id, bill.getLockStatus());
            throw new XfException("对账单状态已变更，请刷新重试", 409);
        }
        log.info("[对账单] 月结锁定成功: billNo={}, operator={}", bill.getBillNo(), operatorId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unlock(Long id, String reason, Long operatorId) {
        if (StringUtils.isBlank(reason)) {
            throw new XfException("反锁原因必填", 400);
        }
        CarrierPayableBill bill = baseMapper.selectById(id);
        if (bill == null) {
            log.warn("[对账单] 反锁失败：对账单不存在: id={}", id);
            throw new XfException("对账单不存在", 404);
        }
        if (bill.getLockStatus() == null || bill.getLockStatus() != CarrierPayableBill.LOCK_STATUS_LOCKED) {
            log.warn("[对账单] 反锁失败：对账单未锁定: id={}, lockStatus={}", id, bill.getLockStatus());
            throw new XfException("对账单未锁定，无需反锁", 400);
        }
        LocalDateTime now = LocalDateTime.now();
        boolean updated = unlockByCas(id, reason, operatorId, now);
        if (!updated) {
            log.warn("[对账单] 反锁失败：CAS 未命中（并发或已反锁）: id={}", id);
            throw new XfException("对账单状态已变更，请刷新重试", 409);
        }
        log.info("[对账单] 反锁成功: billNo={}, operator={}, reason={}", bill.getBillNo(), operatorId,
                StringUtils.left(reason, 50));
    }

    /**
     * 锁定 CAS 落库（抽为独立方法便于单测覆写；生产语义见 {@link #lock}）。
     * 条件带 lock_status=未锁定，并发下只可能一方成功。
     */
    protected boolean lockByCas(Long id, Long operatorId, LocalDateTime now) {
        return lambdaUpdate()
                .eq(CarrierPayableBill::getId, id)
                .eq(CarrierPayableBill::getLockStatus, CarrierPayableBill.LOCK_STATUS_UNLOCKED)
                .set(CarrierPayableBill::getLockStatus, CarrierPayableBill.LOCK_STATUS_LOCKED)
                .set(CarrierPayableBill::getLockBy, operatorId)
                .set(CarrierPayableBill::getLockTime, now)
                .set(CarrierPayableBill::getUpdateBy, operatorId)
                .set(CarrierPayableBill::getUpdateTime, now)
                .update();
    }

    /**
     * 反锁 CAS 落库（抽为独立方法便于单测覆写；生产语义见 {@link #unlock}）。
     * 原因留痕（截断 200），操作人/时间随更新写入。
     */
    protected boolean unlockByCas(Long id, String reason, Long operatorId, LocalDateTime now) {
        return lambdaUpdate()
                .eq(CarrierPayableBill::getId, id)
                .eq(CarrierPayableBill::getLockStatus, CarrierPayableBill.LOCK_STATUS_LOCKED)
                .set(CarrierPayableBill::getLockStatus, CarrierPayableBill.LOCK_STATUS_UNLOCKED)
                .set(CarrierPayableBill::getUnlockBy, operatorId)
                .set(CarrierPayableBill::getUnlockTime, now)
                .set(CarrierPayableBill::getUnlockReason, StringUtils.left(reason, 200))
                .set(CarrierPayableBill::getUpdateBy, operatorId)
                .set(CarrierPayableBill::getUpdateTime, now)
                .update();
    }

    /**
     * 重算账单总额：Σ(归集应付金额) + Σ(差异金额)。仅在待确认态调用，
     * 保证账单一旦确认/付款后金额不再漂移。
     */
    private void recalcAmount(Long billId, Long operatorId, LocalDateTime now) {
        BigDecimal payableSum = payableMapper.selectList(
                        new LambdaQueryWrapper<CarrierPayable>().eq(CarrierPayable::getBillId, billId))
                .stream()
                .map(p -> p.getAmount() == null ? BigDecimal.ZERO : p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal diffSum = diffMapper.selectList(
                        new LambdaQueryWrapper<CarrierPayableBillDiff>().eq(CarrierPayableBillDiff::getBillId, billId))
                .stream()
                .map(d -> d.getAmount() == null ? BigDecimal.ZERO : d.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        CarrierPayableBill upd = new CarrierPayableBill();
        upd.setId(billId);
        upd.setTotalAmount(payableSum.add(diffSum));
        upd.setDiffAmount(diffSum);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
    }

    /**
     * 解析月份：空 = 当前月；非 yyyy-MM 格式直接拒绝（避免静默按当月出账）。
     */
    private YearMonth parseMonth(String month) {
        if (StringUtils.isBlank(month)) {
            return YearMonth.now();
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("月份格式应为 yyyy-MM，例如 2026-12");
        }
    }
}
