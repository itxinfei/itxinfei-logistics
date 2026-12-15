package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CarrierPayable;
import com.itxinfei.logistics.entity.ExportLog;
import com.itxinfei.logistics.mapper.CarrierPayableMapper;
import com.itxinfei.logistics.mapper.ExportLogMapper;
import com.itxinfei.logistics.service.ICarrierPayableService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 承运商应付实现（《79》卡 D ①）
 *
 * <p>金额口径：POD-06 协议价费率卡尚未建，本阶段取 yml 的
 * {@code finance.carrier-payable.fixed-amount}（元/趟），并在 price_source 记 CONFIG_FIXED；
 * 费率卡落地后改为按卡计算并写 RATE_CARD，表结构不变。
 * <b>禁止在代码里写死金额</b>——数值只能来自配置。</p>
 *
 * <p>幂等：uk_tenant_tran 兜底；并发窗口撞键时回查既有行返回 null，不报错。</p>
 */
@Slf4j
@Service
public class CarrierPayableServiceImpl extends ServiceImpl<CarrierPayableMapper, CarrierPayable>
        implements ICarrierPayableService {

    @Autowired
    private CustomIdGenerator idGenerator;

    @Autowired
    private ExportLogMapper exportLogMapper;

    /** 过渡口径：外协承运商每趟固定应付（元）。费率卡（POD-06）建好后废弃此项 */
    @Value("${finance.carrier-payable.fixed-amount:200.00}")
    private BigDecimal fixedAmount;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarrierPayable generate(Long tranOrderId, Long carrierId, Long truckId, Long operatorId) {
        if (tranOrderId == null || carrierId == null) {
            log.warn("[承运商应付] 参数不全，跳过生成: tranOrderId={}, carrierId={}", tranOrderId, carrierId);
            return null;
        }
        CarrierPayable existed = lambdaQuery()
                .eq(CarrierPayable::getTranOrderId, tranOrderId)
                .one();
        if (existed != null) {
            log.info("[承运商应付] 运输任务[{}]应付已存在，幂等跳过: payableNo={}",
                    tranOrderId, existed.getPayableNo());
            return null;
        }
        BigDecimal amount = fixedAmount == null ? BigDecimal.ZERO : fixedAmount;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            // 金额没配就不落 0 元应付：0 元单进了对账页只会制造噪音
            log.warn("[承运商应付] finance.carrier-payable.fixed-amount 未配置或为 0，运输任务[{}]不生成应付",
                    tranOrderId);
            return null;
        }

        Long id = idGenerator.nextId(new CarrierPayable());
        LocalDateTime now = LocalDateTime.now();
        CarrierPayable payable = new CarrierPayable();
        payable.setId(id);
        payable.setPayableNo("CP" + id);
        payable.setTranOrderId(tranOrderId);
        payable.setCarrierId(carrierId);
        payable.setTruckId(truckId);
        payable.setAmount(amount);
        payable.setPriceSource(CarrierPayable.PRICE_SOURCE_CONFIG_FIXED);
        payable.setStatus(CarrierPayable.STATUS_PENDING);
        payable.setCreateBy(operatorId);
        payable.setCreateTime(now);
        payable.setUpdateBy(operatorId);
        payable.setUpdateTime(now);
        try {
            baseMapper.insert(payable);
        } catch (DuplicateKeyException e) {
            log.info("[承运商应付] 运输任务[{}]应付已由并发请求生成，幂等返回", tranOrderId);
            return null;
        }
        log.info("[承运商应付] 生成成功: payableNo={}, 运输任务={}, 承运商={}, 金额={}, 口径={}",
                payable.getPayableNo(), tranOrderId, carrierId, amount, payable.getPriceSource());
        return payable;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirm(Long id, Long operatorId, String remark) {
        CarrierPayable payable = baseMapper.selectById(id);
        if (payable == null || payable.getStatus() == null || payable.getStatus() != CarrierPayable.STATUS_PENDING) {
            log.warn("[承运商应付] 确认失败：不存在或状态非待确认: id={}, status={}",
                    id, payable == null ? null : payable.getStatus());
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        CarrierPayable upd = new CarrierPayable();
        upd.setId(id);
        upd.setStatus(CarrierPayable.STATUS_CONFIRMED);
        upd.setConfirmBy(operatorId);
        upd.setConfirmTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (StringUtils.isNotBlank(remark)) {
            upd.setRemark(remark);
        }
        baseMapper.updateById(upd);
        log.info("[承运商应付] 确认成功: id={}, payableNo={}, 操作人={}", id, payable.getPayableNo(), operatorId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean writeOff(Long id, Long operatorId) {
        CarrierPayable payable = baseMapper.selectById(id);
        if (payable == null || payable.getStatus() == null || payable.getStatus() != CarrierPayable.STATUS_CONFIRMED) {
            log.warn("[承运商应付] 核销失败：不存在或状态非已确认: id={}, status={}",
                    id, payable == null ? null : payable.getStatus());
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        CarrierPayable upd = new CarrierPayable();
        upd.setId(id);
        upd.setStatus(CarrierPayable.STATUS_WRITTEN_OFF);
        upd.setWriteOffBy(operatorId);
        upd.setWriteOffTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[承运商应付] 核销成功: id={}, payableNo={}, 操作人={}", id, payable.getPayableNo(), operatorId);
        return true;
    }

    @Override
    public IPage<CarrierPayable> page(Integer page, Integer pageSize, String payableNo,
                                      Long carrierId, Integer status) {
        return lambdaQuery()
                .like(StringUtils.isNotBlank(payableNo), CarrierPayable::getPayableNo, payableNo)
                .eq(carrierId != null, CarrierPayable::getCarrierId, carrierId)
                .eq(status != null, CarrierPayable::getStatus, status)
                .orderByDesc(CarrierPayable::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public List<CarrierPayable> monthDetail(String month) {
        YearMonth ym;
        try {
            ym = StringUtils.isBlank(month) ? YearMonth.now() : YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("月份格式应为 yyyy-MM");
        }
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.atEndOfMonth().atTime(23, 59, 59);
        return list(new LambdaQueryWrapper<CarrierPayable>()
                .ge(CarrierPayable::getCreateTime, from)
                .le(CarrierPayable::getCreateTime, to)
                .orderByAsc(CarrierPayable::getCreateTime));
    }

    @Override
    public BigDecimal sumAmount(Long carrierId, LocalDate start, LocalDate end, Integer status) {
        if (carrierId == null) {
            return BigDecimal.ZERO;
        }
        LambdaQueryWrapper<CarrierPayable> wrapper = new LambdaQueryWrapper<CarrierPayable>()
                .eq(CarrierPayable::getCarrierId, carrierId)
                .eq(status != null, CarrierPayable::getStatus, status)
                .isNull(CarrierPayable::getBillId)
                .ge(start != null, CarrierPayable::getCreateTime, start == null ? null : start.atStartOfDay())
                .lt(end != null, CarrierPayable::getCreateTime, end == null ? null : end.plusDays(1).atStartOfDay());
        return list(wrapper).stream()
                .map(p -> p.getAmount() == null ? BigDecimal.ZERO : p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** 导出列白名单（顺序即 CSV 列序；新增列必须同步这里，禁止由前端自由拼列） */
    private static final List<String> EXPORT_COLUMNS = List.of(
            "应付单号", "运输任务", "车辆", "金额(元)", "计价口径", "状态", "确认时间", "核销时间", "备注");

    @Override
    public Map<String, Object> monthlySummary(Long carrierId, String month) {
        if (carrierId == null) {
            throw new IllegalArgumentException("承运商id不能为空");
        }
        YearMonth ym = parseMonth(month);
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.plusMonths(1).atDay(1).atStartOfDay();

        // 按生成时间归月：应付在运输任务交付时落库，交付月即成本发生月
        List<CarrierPayable> items = lambdaQuery()
                .eq(CarrierPayable::getCarrierId, carrierId)
                .ge(CarrierPayable::getCreateTime, from)
                .lt(CarrierPayable::getCreateTime, to)
                .orderByAsc(CarrierPayable::getCreateTime)
                .list();

        int pendingCount = 0, confirmedCount = 0, writtenOffCount = 0;
        BigDecimal total = BigDecimal.ZERO, pendingAmount = BigDecimal.ZERO,
                confirmedAmount = BigDecimal.ZERO, writtenOffAmount = BigDecimal.ZERO;
        for (CarrierPayable p : items) {
            BigDecimal amount = p.getAmount() == null ? BigDecimal.ZERO : p.getAmount();
            total = total.add(amount);
            Integer status = p.getStatus();
            if (status != null && status == CarrierPayable.STATUS_PENDING) {
                pendingCount++;
                pendingAmount = pendingAmount.add(amount);
            } else if (status != null && status == CarrierPayable.STATUS_CONFIRMED) {
                confirmedCount++;
                confirmedAmount = confirmedAmount.add(amount);
            } else if (status != null && status == CarrierPayable.STATUS_WRITTEN_OFF) {
                writtenOffCount++;
                writtenOffAmount = writtenOffAmount.add(amount);
            }
        }

        Map<String, Object> vo = new HashMap<>();
        vo.put("carrierId", carrierId);
        vo.put("month", ym.toString());
        vo.put("payableCount", items.size());
        vo.put("totalAmount", total);
        vo.put("pendingCount", pendingCount);
        vo.put("pendingAmount", pendingAmount);
        vo.put("confirmedCount", confirmedCount);
        vo.put("confirmedAmount", confirmedAmount);
        vo.put("writtenOffCount", writtenOffCount);
        vo.put("writtenOffAmount", writtenOffAmount);
        // 未确认金额 = 待确认金额，是与承运商对账时必须先谈拢的部分
        vo.put("unconfirmedAmount", pendingAmount);
        vo.put("items", items);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> exportRows(Long carrierId, String month, Long operatorId) {
        Map<String, Object> summary = monthlySummary(carrierId, month);
        @SuppressWarnings("unchecked")
        List<CarrierPayable> items = (List<CarrierPayable>) summary.get("items");

        List<Map<String, Object>> rows = new ArrayList<>(items.size());
        for (CarrierPayable p : items) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("应付单号", p.getPayableNo());
            row.put("运输任务", p.getTranOrderId() == null ? "" : String.valueOf(p.getTranOrderId()));
            row.put("车辆", p.getTruckId() == null ? "" : String.valueOf(p.getTruckId()));
            row.put("金额(元)", p.getAmount() == null ? "0.00" : p.getAmount().toPlainString());
            row.put("计价口径", CarrierPayable.PRICE_SOURCE_RATE_CARD.equals(p.getPriceSource()) ? "费率卡" : "固定价");
            row.put("状态", STATUS_LABELS.getOrDefault(p.getStatus(), String.valueOf(p.getStatus())));
            row.put("确认时间", p.getConfirmTime() == null ? "" : p.getConfirmTime().toString());
            row.put("核销时间", p.getWriteOffTime() == null ? "" : p.getWriteOffTime().toString());
            row.put("备注", p.getRemark() == null ? "" : p.getRemark());
            rows.add(row);
        }

        // 导出留痕：谁、何时、什么条件、哪几列、多少行
        Long logId = idGenerator.nextId(new ExportLog());
        ExportLog exportLog = new ExportLog();
        exportLog.setId(logId);
        exportLog.setExportNo("EX" + logId);
        exportLog.setBizType(ExportLog.BIZ_CARRIER_PAYABLE_MONTHLY);
        exportLog.setQueryParams(StringUtils.left(
                "carrierId=" + carrierId + "&month=" + summary.get("month"), 500));
        exportLog.setColumnWhitelist(StringUtils.left(String.join(",", EXPORT_COLUMNS), 500));
        exportLog.setRowCount(rows.size());
        exportLog.setOperatorId(operatorId);
        exportLog.setCreateTime(LocalDateTime.now());
        exportLogMapper.insert(exportLog);
        log.info("[承运商应付] 月结导出: carrierId={}, month={}, 行数={}, 留痕号={}",
                carrierId, summary.get("month"), rows.size(), exportLog.getExportNo());
        return rows;
    }

    /** 状态文案（对外导出用，与前端标签一致） */
    private static final Map<Integer, String> STATUS_LABELS = Map.of(
            CarrierPayable.STATUS_PENDING, "待确认",
            CarrierPayable.STATUS_CONFIRMED, "已确认",
            CarrierPayable.STATUS_WRITTEN_OFF, "已核销");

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
