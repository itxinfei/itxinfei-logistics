/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账服务实现（账单导入 / 逐票匹配 / 差异处理 / 确认结算）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.EmsReconcileImportDTO;
import com.itxinfei.logistics.common.exception.BizException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.EmsIntakeRecord;
import com.itxinfei.logistics.entity.EmsReconcileBill;
import com.itxinfei.logistics.entity.EmsReconcileItem;
import com.itxinfei.logistics.mapper.EmsIntakeRecordMapper;
import com.itxinfei.logistics.mapper.EmsReconcileBillMapper;
import com.itxinfei.logistics.mapper.EmsReconcileItemMapper;
import com.itxinfei.logistics.service.IEmsReconcileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * EMS 快递对账服务实现（EMS-04）。
 *
 * <p>匹配口径：账单逐票按运单号精确查 {@code ems_intake_record}（同租户、未删）。
 * 命中的票比对重量，绝对差 ≤ 0.5kg 或相对差 ≤ 10% 视为一致，否则重差异；
 * 未命中的票记「仅账单」；账期内（收件时间落在账期当月）有收件记录、账单里却没有的票记「仅系统」。
 * 系统侧没有渠道单价，所以差异不重算金额，账单金额只留痕给财务核。</p>
 *
 * <p>状态机：导入即 1 已对账 → 2 已确认（要求差异全部处理/忽略）→ 3 已结算；4 已作废。
 * 作废时明细逻辑删空、账单头保留，因此「同渠道同账期」判重只看非作废单，作废后可重新导入（不再踩唯一键）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmsReconcileServiceImpl implements IEmsReconcileService {

    /** 账期格式 yyyy-MM */
    private static final String BILL_MONTH_PATTERN = "\\d{4}-\\d{2}";

    /** 详情单次最多返回的明细行数（账单本身是导入行，量级可控） */
    private static final int MAX_DETAIL_ROWS = 1000;

    private static final int MAX_HANDLE_REMARK = 255;

    private final EmsReconcileBillMapper billMapper;
    private final EmsReconcileItemMapper itemMapper;
    private final EmsIntakeRecordMapper intakeMapper;

    // ==================== 导入与匹配 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmsReconcileBill importBill(EmsReconcileImportDTO dto, Long operator) {
        if (dto == null) {
            throw BizException.validFail("导入内容不能为空");
        }
        if (!StringUtils.hasText(dto.getProviderCode())) {
            throw BizException.validFail("请选择快递渠道");
        }
        String billMonth = normalizeMonth(dto.getBillMonth());
        if (dto.getItems() == null || dto.getItems().isEmpty()) {
            throw BizException.validFail("账单明细不能为空");
        }
        String providerCode = dto.getProviderCode().trim();

        // 同渠道同账期只允许一张有效账单；作废单不参与判重，作废后可重导
        Long exists = billMapper.selectCount(new LambdaQueryWrapper<EmsReconcileBill>()
                .eq(EmsReconcileBill::getProviderCode, providerCode)
                .eq(EmsReconcileBill::getBillMonth, billMonth)
                .ne(EmsReconcileBill::getStatus, EmsReconcileBill.STATUS_VOID));
        if (exists != null && exists > 0) {
            throw BizException.validFail("该渠道账期已有对账单，如需重做请先作废原单");
        }

        // 运单号去重（同号多行取首行），空行跳过
        Map<String, EmsReconcileImportDTO.Line> lineMap = new LinkedHashMap<>();
        for (EmsReconcileImportDTO.Line line : dto.getItems()) {
            if (line == null || !StringUtils.hasText(line.getWaybillNo())) {
                continue;
            }
            String waybillNo = line.getWaybillNo().trim();
            lineMap.putIfAbsent(waybillNo, line);
        }
        if (lineMap.isEmpty()) {
            throw BizException.validFail("账单明细没有有效运单号");
        }

        LocalDateTime now = LocalDateTime.now();
        String ym = billMonth.replace("-", "");
        EmsReconcileBill bill = new EmsReconcileBill();
        bill.setBillNo(nextBillNo(ym));
        bill.setProviderCode(providerCode);
        bill.setProviderName(StringUtils.hasText(dto.getProviderName()) ? dto.getProviderName().trim() : providerCode);
        bill.setStationId(dto.getStationId());
        bill.setBillMonth(billMonth);
        bill.setTotalCount(lineMap.size());
        bill.setTotalAmount(sumAmount(lineMap));
        bill.setStatus(EmsReconcileBill.STATUS_RECONCILED);
        bill.setReconcileTime(now);
        bill.setRemark(dto.getRemark());
        bill.setCreateBy(operator);
        bill.setCreateTime(now);
        bill.setUpdateTime(now);
        bill.setDeleted(0);
        // uk_tenant_bill_no：同月并发导入可能撞号，换号重试（作废单保留旧号，不影响新单）
        for (int attempt = 1; ; attempt++) {
            try {
                billMapper.insert(bill);
                break;
            } catch (DuplicateKeyException e) {
                if (attempt >= 3) {
                    log.info("[EMS对账] 单号连续撞键: providerCode={}, month={}", providerCode, billMonth);
                    throw BizException.validFail("对账单号冲突，请重试");
                }
                log.info("[EMS对账] 单号撞键换号重试: 第{}次, billNo={}", attempt, bill.getBillNo());
                bill.setId(null);
                bill.setBillNo(nextBillNo(ym));
            }
        }

        reconcileBill(bill, lineMap, operator);
        billMapper.updateById(bill);
        log.info("[EMS对账] 账单导入完成: billNo={}, provider={}, month={}, 票数={}, 金额={}, 一致={}, 差异={}",
                bill.getBillNo(), providerCode, billMonth, bill.getTotalCount(), bill.getTotalAmount(),
                bill.getMatchCount(), bill.getDiffCount());
        return bill;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmsReconcileBill reReconcile(Long billId, Long operator) {
        EmsReconcileBill bill = requireBill(billId);
        if (bill.getStatus() != null && bill.getStatus() == EmsReconcileBill.STATUS_VOID) {
            throw BizException.validFail("对账单已作废，不能重新匹配");
        }
        if (bill.getStatus() != null && bill.getStatus() == EmsReconcileBill.STATUS_SETTLED) {
            throw BizException.validFail("对账单已结算，不能重新匹配");
        }
        // 从当前有效明细还原账单原始行（「仅系统」行没有账单数据，跳过）
        List<EmsReconcileItem> olds = itemMapper.selectList(new LambdaQueryWrapper<EmsReconcileItem>()
                .eq(EmsReconcileItem::getBillId, bill.getId()));
        Map<String, EmsReconcileImportDTO.Line> lineMap = new LinkedHashMap<>();
        for (EmsReconcileItem old : olds) {
            if (old.getDiffType() != null && old.getDiffType() == EmsReconcileItem.DIFF_SYSTEM_ONLY) {
                continue;
            }
            if (lineMap.containsKey(old.getWaybillNo())) {
                continue;
            }
            EmsReconcileImportDTO.Line line = new EmsReconcileImportDTO.Line();
            line.setWaybillNo(old.getWaybillNo());
            line.setWeight(old.getBillWeight());
            line.setAmount(old.getBillAmount());
            lineMap.put(old.getWaybillNo(), line);
        }
        if (lineMap.isEmpty()) {
            throw BizException.validFail("对账单明细已清空，无法重新匹配，请作废后重新导入");
        }
        // 逻辑删旧明细，按当前收件清单重算
        for (EmsReconcileItem old : olds) {
            itemMapper.deleteById(old.getId());
        }
        bill.setTotalCount(lineMap.size());
        bill.setTotalAmount(sumAmount(lineMap));
        bill.setStatus(EmsReconcileBill.STATUS_RECONCILED);
        bill.setReconcileTime(LocalDateTime.now());
        bill.setUpdateBy(operator);
        bill.setUpdateTime(LocalDateTime.now());
        reconcileBill(bill, lineMap, operator);
        billMapper.updateById(bill);
        log.info("[EMS对账] 重新匹配完成: billNo={}, 一致={}, 差异={}",
                bill.getBillNo(), bill.getMatchCount(), bill.getDiffCount());
        return bill;
    }

    /**
     * 逐票匹配并落明细，同时把汇总回写进账单对象（不落库，由调用方 update）。
     *
     * <p>差异汇总口径：{@code systemCount} 为账单中命中系统收件记录的票数，
     * {@code matchCount} 为重量也一致的票数，{@code diffCount} 为差异行总数（含「仅系统」侧）。</p>
     */
    private void reconcileBill(EmsReconcileBill bill, Map<String, EmsReconcileImportDTO.Line> lineMap, Long operator) {
        YearMonth yearMonth = YearMonth.parse(bill.getBillMonth());
        LocalDateTime monthStart = yearMonth.atDay(1).atStartOfDay();
        LocalDateTime nextMonthStart = yearMonth.plusMonths(1).atDay(1).atStartOfDay();
        LocalDateTime now = LocalDateTime.now();

        int systemCount = 0;
        int matchCount = 0;
        int diffCount = 0;
        List<EmsReconcileItem> items = new ArrayList<>(lineMap.size());

        for (Map.Entry<String, EmsReconcileImportDTO.Line> entry : lineMap.entrySet()) {
            String waybillNo = entry.getKey();
            EmsReconcileImportDTO.Line line = entry.getValue();
            EmsIntakeRecord intake = intakeMapper.selectOne(new LambdaQueryWrapper<EmsIntakeRecord>()
                    .eq(EmsIntakeRecord::getWaybillNo, waybillNo)
                    .last("LIMIT 1"));

            EmsReconcileItem item = newItem(bill.getId(), waybillNo, operator, now);
            item.setBillWeight(line.getWeight());
            item.setBillAmount(line.getAmount() == null ? BigDecimal.ZERO : line.getAmount());
            if (intake != null) {
                systemCount++;
                item.setSystemFound(1);
                item.setSystemWeight(intake.getGrossWeight());
                item.setSystemPieceCount(intake.getPieceCount());
                int diffType = resolveDiffType(line.getWeight(), intake.getGrossWeight());
                item.setDiffType(diffType);
                if (diffType == EmsReconcileItem.DIFF_MATCH) {
                    matchCount++;
                } else {
                    diffCount++;
                }
            } else {
                item.setSystemFound(0);
                item.setDiffType(EmsReconcileItem.DIFF_BILL_ONLY);
                diffCount++;
            }
            items.add(item);
        }

        // 反查系统侧：账期内有收件记录、账单里没有的票（渠道漏计费/待补收）
        List<EmsIntakeRecord> intakes = intakeMapper.selectList(new LambdaQueryWrapper<EmsIntakeRecord>()
                .ge(EmsIntakeRecord::getCreateTime, monthStart)
                .lt(EmsIntakeRecord::getCreateTime, nextMonthStart));
        for (EmsIntakeRecord intake : intakes) {
            if (intake.getWaybillNo() == null || lineMap.containsKey(intake.getWaybillNo())) {
                continue;
            }
            EmsReconcileItem item = newItem(bill.getId(), intake.getWaybillNo(), operator, now);
            item.setSystemFound(1);
            item.setSystemWeight(intake.getGrossWeight());
            item.setSystemPieceCount(intake.getPieceCount());
            item.setDiffType(EmsReconcileItem.DIFF_SYSTEM_ONLY);
            items.add(item);
            diffCount++;
        }

        for (EmsReconcileItem item : items) {
            itemMapper.insert(item);
        }
        bill.setSystemCount(systemCount);
        bill.setMatchCount(matchCount);
        bill.setDiffCount(diffCount);
    }

    /** 组装一条对账明细（公共字段） */
    private EmsReconcileItem newItem(Long billId, String waybillNo, Long operator, LocalDateTime now) {
        EmsReconcileItem item = new EmsReconcileItem();
        item.setBillId(billId);
        item.setWaybillNo(waybillNo);
        item.setHandleStatus(EmsReconcileItem.HANDLE_PENDING);
        item.setCreateBy(operator);
        item.setCreateTime(now);
        item.setDeleted(0);
        return item;
    }

    /**
     * 重量差异判定：绝对差 ≤ 0.5kg 或相对差 ≤ 10% 判一致，否则重量差异；任一侧缺重量不判差异。
     *
     * <p>做成 static 供单测直接验口径，不必为纯函数去桩 mapper。</p>
     */
    static int resolveDiffType(BigDecimal billWeight, BigDecimal systemWeight) {
        if (billWeight == null || systemWeight == null) {
            return EmsReconcileItem.DIFF_MATCH;
        }
        BigDecimal diff = billWeight.subtract(systemWeight).abs();
        if (diff.compareTo(EmsReconcileItem.WEIGHT_TOLERANCE_KG) <= 0) {
            return EmsReconcileItem.DIFF_MATCH;
        }
        BigDecimal base = systemWeight.abs().compareTo(BigDecimal.ZERO) == 0
                ? billWeight.abs() : systemWeight.abs();
        if (base.compareTo(BigDecimal.ZERO) > 0
                && diff.divide(base, 4, RoundingMode.HALF_UP)
                .compareTo(EmsReconcileItem.WEIGHT_TOLERANCE_RATE) <= 0) {
            return EmsReconcileItem.DIFF_MATCH;
        }
        return EmsReconcileItem.DIFF_WEIGHT;
    }

    // ==================== 查询 ====================

    @Override
    public Page<EmsReconcileBill> billPage(int page, int pageSize, String providerCode, String billMonth, Integer status) {
        LambdaQueryWrapper<EmsReconcileBill> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(providerCode)) {
            wrapper.eq(EmsReconcileBill::getProviderCode, providerCode.trim());
        }
        if (StringUtils.hasText(billMonth)) {
            wrapper.eq(EmsReconcileBill::getBillMonth, billMonth.trim());
        }
        if (status != null) {
            wrapper.eq(EmsReconcileBill::getStatus, status);
        }
        wrapper.orderByDesc(EmsReconcileBill::getBillMonth)
                .orderByDesc(EmsReconcileBill::getId);
        return billMapper.selectPage(
                new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    public Map<String, Object> billDetail(Long billId) {
        EmsReconcileBill bill = requireBill(billId);
        LambdaQueryWrapper<EmsReconcileItem> wrapper = new LambdaQueryWrapper<EmsReconcileItem>()
                .eq(EmsReconcileItem::getBillId, bill.getId())
                .orderByAsc(EmsReconcileItem::getDiffType)
                .orderByAsc(EmsReconcileItem::getId)
                .last("LIMIT " + MAX_DETAIL_ROWS);
        List<EmsReconcileItem> items = itemMapper.selectList(wrapper);

        // 差异待处理计数：确认前的门禁依据，前端也用它显示「还有几条待处理」
        long pendingDiff = 0L;
        for (EmsReconcileItem item : items) {
            boolean isDiff = item.getDiffType() != null && item.getDiffType() != EmsReconcileItem.DIFF_MATCH;
            boolean isPending = item.getHandleStatus() == null
                    || item.getHandleStatus() == EmsReconcileItem.HANDLE_PENDING;
            if (isDiff && isPending) {
                pendingDiff++;
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bill", bill);
        data.put("items", items);
        data.put("pendingDiff", pendingDiff);
        data.put("voided", bill.getStatus() != null && bill.getStatus() == EmsReconcileBill.STATUS_VOID);
        return data;
    }

    // ==================== 差异处理与状态流转 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean handleItem(Long itemId, Integer handleStatus, String remark, Long operator) {
        if (handleStatus == null
                || (handleStatus != EmsReconcileItem.HANDLE_DONE && handleStatus != EmsReconcileItem.HANDLE_IGNORED)) {
            throw BizException.validFail("处理结果只能是已处理或已忽略");
        }
        if (remark != null && remark.length() > MAX_HANDLE_REMARK) {
            throw BizException.validFail("处理说明不能超过 " + MAX_HANDLE_REMARK + " 字");
        }
        EmsReconcileItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw BizException.validFail("对账明细不存在");
        }
        if (item.getDiffType() != null && item.getDiffType() == EmsReconcileItem.DIFF_MATCH) {
            throw BizException.validFail("一致的票不需要处理");
        }
        EmsReconcileBill bill = requireBill(item.getBillId());
        if (bill.getStatus() != null && bill.getStatus() >= EmsReconcileBill.STATUS_CONFIRMED) {
            throw BizException.validFail("对账单已确认，不能再修改差异处理结果");
        }
        item.setHandleStatus(handleStatus);
        item.setHandleRemark(remark);
        item.setHandleBy(operator);
        item.setHandleTime(LocalDateTime.now());
        itemMapper.updateById(item);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirmBill(Long billId, Long operator) {
        EmsReconcileBill bill = requireBill(billId);
        if (bill.getStatus() == null || bill.getStatus() != EmsReconcileBill.STATUS_RECONCILED) {
            throw BizException.validFail("只有已对账状态的对账单可以确认");
        }
        Long pending = itemMapper.selectCount(new LambdaQueryWrapper<EmsReconcileItem>()
                .eq(EmsReconcileItem::getBillId, bill.getId())
                .ne(EmsReconcileItem::getDiffType, EmsReconcileItem.DIFF_MATCH)
                .eq(EmsReconcileItem::getHandleStatus, EmsReconcileItem.HANDLE_PENDING));
        if (pending != null && pending > 0) {
            throw BizException.validFail("还有 " + pending + " 条差异未处理，请先处理或忽略后再确认");
        }
        bill.setStatus(EmsReconcileBill.STATUS_CONFIRMED);
        bill.setConfirmBy(operator);
        bill.setConfirmTime(LocalDateTime.now());
        bill.setUpdateBy(operator);
        bill.setUpdateTime(LocalDateTime.now());
        billMapper.updateById(bill);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean settleBill(Long billId, Long operator) {
        EmsReconcileBill bill = requireBill(billId);
        if (bill.getStatus() == null || bill.getStatus() != EmsReconcileBill.STATUS_CONFIRMED) {
            throw BizException.validFail("只有已确认的对账单可以结算");
        }
        bill.setStatus(EmsReconcileBill.STATUS_SETTLED);
        bill.setSettleBy(operator);
        bill.setSettleTime(LocalDateTime.now());
        bill.setUpdateBy(operator);
        bill.setUpdateTime(LocalDateTime.now());
        billMapper.updateById(bill);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean voidBill(Long billId, String reason, Long operator) {
        if (!StringUtils.hasText(reason)) {
            throw BizException.validFail("请填写作废原因");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > EmsReconcileBill.MAX_REASON_LENGTH) {
            throw BizException.validFail("作废原因不能超过 " + EmsReconcileBill.MAX_REASON_LENGTH + " 字");
        }
        EmsReconcileBill bill = requireBill(billId);
        if (bill.getStatus() != null && bill.getStatus() == EmsReconcileBill.STATUS_SETTLED) {
            throw BizException.validFail("已结算的对账单不允许作废");
        }
        if (bill.getStatus() != null && bill.getStatus() == EmsReconcileBill.STATUS_VOID) {
            throw BizException.validFail("对账单已作废");
        }
        // 明细逻辑删空：作废后同渠道同账期可重新导入，历史差异不再参与匹配
        List<EmsReconcileItem> items = itemMapper.selectList(new LambdaQueryWrapper<EmsReconcileItem>()
                .eq(EmsReconcileItem::getBillId, bill.getId()));
        for (EmsReconcileItem item : items) {
            itemMapper.deleteById(item.getId());
        }
        bill.setStatus(EmsReconcileBill.STATUS_VOID);
        bill.setVoidBy(operator);
        bill.setVoidTime(LocalDateTime.now());
        bill.setVoidReason(trimmed);
        bill.setUpdateBy(operator);
        bill.setUpdateTime(LocalDateTime.now());
        billMapper.updateById(bill);
        log.info("[EMS对账] 账单作废: billNo={}, reason={}", bill.getBillNo(), trimmed);
        return true;
    }

    // ==================== 内部工具 ====================

    private EmsReconcileBill requireBill(Long billId) {
        if (billId == null) {
            throw BizException.validFail("对账单ID不能为空");
        }
        EmsReconcileBill bill = billMapper.selectById(billId);
        if (bill == null) {
            throw BizException.validFail("对账单不存在");
        }
        return bill;
    }

    /** 账期校验并规整成 yyyy-MM */
    private String normalizeMonth(String raw) {
        if (!StringUtils.hasText(raw) || !raw.trim().matches(BILL_MONTH_PATTERN)) {
            throw BizException.validFail("账期格式必须为 yyyy-MM");
        }
        String month = raw.trim();
        int monthValue = Integer.parseInt(month.substring(5, 7));
        if (monthValue < 1 || monthValue > 12) {
            throw BizException.validFail("账期月份必须在 01~12 之间");
        }
        return month;
    }

    /** 账单金额合计（空按 0 计，两位小数） */
    private BigDecimal sumAmount(Map<String, EmsReconcileImportDTO.Line> lineMap) {
        BigDecimal total = BigDecimal.ZERO;
        for (EmsReconcileImportDTO.Line line : lineMap.values()) {
            if (line.getAmount() != null) {
                total = total.add(line.getAmount());
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    /** 账单号：RC + yyyyMM + 三位序号（本租户同月已有张数 + 1） */
    private String nextBillNo(String ym) {
        Long count = billMapper.selectCount(new LambdaQueryWrapper<EmsReconcileBill>()
                .likeRight(EmsReconcileBill::getBillNo, EmsReconcileBill.BILL_NO_PREFIX + ym));
        long seq = (count == null ? 0L : count) + 1L;
        return EmsReconcileBill.BILL_NO_PREFIX + ym + String.format("%03d", seq);
    }
}
