package com.itxinfei.logistics.service.carrier.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.carrier.CarrierKpiMonth;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.carrier.XfCarrierBid;
import com.itxinfei.logistics.entity.transportline.XfTransportLine;
import com.itxinfei.logistics.mapper.carrier.CarrierKpiMonthMapper;
import com.itxinfei.logistics.mapper.carrier.XfCarrierBidMapper;
import com.itxinfei.logistics.service.carrier.IPdCarrierBidService;
import com.itxinfei.logistics.service.carrier.IPdCarrierService;
import com.itxinfei.logistics.service.transportline.IPdTransportLineService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 承运商线路竞价报价服务实现（CAP-01 ④ 改完版）
 *
 * <p>口径：
 * <ul>
 *   <li>计价单位 1 元/趟 / 2 元/吨 / 3 元/方，空默认 1；编辑不允许改单位、线路、承运商；</li>
 *   <li>准入从严：承运商必须「合作中 + 道路运输许可证已登记 + 有效期未过期」（到期当天即算过期），
 *       报价、启用、中标、比价四处统一用同一口径（{@link #eligibilityError}）；</li>
 *   <li>有效期重叠按「线路 + 承运商 + 计价单位 + 启用」判定；</li>
 *   <li>中标按「线路 + 计价单位」唯一；</li>
 *   <li>sort：报价升序 → 时效升序 → 近一月准时率降序（无快照排最后）。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class XfCarrierBidServiceImpl extends ServiceImpl<XfCarrierBidMapper, XfCarrierBid>
        implements IPdCarrierBidService {

    /** 择优排序：报价升序 → 时效升序 → 近一月准时率降序（null 最后） */
    static final Comparator<Map<String, Object>> RANK_COMPARATOR = Comparator
            .comparing((Map<String, Object> m) -> (BigDecimal) m.get("price"),
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(m -> (BigDecimal) m.get("estimatedHours"),
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(m -> (BigDecimal) m.get("onTimeRate"),
                    Comparator.nullsLast(Comparator.reverseOrder()));

    @Autowired
    private IPdCarrierService carrierService;
    @Autowired
    private IPdTransportLineService transportLineService;
    @Autowired
    private CarrierKpiMonthMapper carrierKpiMonthMapper;

    @Override
    public XfCarrierBid saveBid(XfCarrierBid bid, Long operator) {
        validateBid(bid);
        XfTransportLine line = transportLineService.getById(bid.getLineId());
        if (line == null) {
            throw new IllegalArgumentException("线路不存在：" + bid.getLineId());
        }
        XfCarrier carrier = carrierService.getById(bid.getCarrierId());
        if (carrier == null) {
            throw new IllegalArgumentException("承运商不存在：" + bid.getCarrierId());
        }
        String ineligible = eligibilityError(carrier, LocalDate.now());
        if (ineligible != null) {
            throw new IllegalArgumentException(ineligible);
        }
        // 线路/承运商名称以库内为准，不信任前端传值
        bid.setLineName(line.getName());
        bid.setCarrierName(carrier.getName());
        if (StringUtils.isBlank(bid.getRemark())) {
            bid.setRemark(null);
        }
        LocalDateTime now = LocalDateTime.now();
        if (bid.getId() == null) {
            bid.setPriceUnit(bid.getPriceUnit() == null ? XfCarrierBid.PRICE_UNIT_TRIP : bid.getPriceUnit());
            bid.setStatus(bid.getStatus() != null && bid.getStatus() == XfCarrierBid.STATUS_DISABLED
                    ? XfCarrierBid.STATUS_DISABLED : XfCarrierBid.STATUS_ENABLED);
            if (bid.getStatus() == XfCarrierBid.STATUS_ENABLED) {
                checkOverlap(bid.getLineId(), bid.getCarrierId(), bid.getPriceUnit(),
                        bid.getValidFrom(), bid.getValidTo(), null, bid.getLineName());
            }
            bid.setAwarded(XfCarrierBid.AWARDED_NO);
            bid.setAwardTime(null);
            bid.setCreateBy(operator);
            bid.setCreateTime(now);
            save(bid);
        } else {
            XfCarrierBid exists = getById(bid.getId());
            if (exists == null) {
                throw new IllegalArgumentException("报价记录不存在：" + bid.getId());
            }
            if (!Objects.equals(exists.getLineId(), bid.getLineId())
                    || !Objects.equals(exists.getCarrierId(), bid.getCarrierId())) {
                throw new IllegalArgumentException("线路、承运商不允许修改，请停用原报价后重新新增");
            }
            if (bid.getPriceUnit() == null) {
                bid.setPriceUnit(exists.getPriceUnit());
            } else if (!Objects.equals(exists.getPriceUnit(), bid.getPriceUnit())) {
                throw new IllegalArgumentException("计价单位不允许修改，请停用原报价后重新新增");
            }
            bid.setStatus(bid.getStatus() != null && bid.getStatus() == XfCarrierBid.STATUS_DISABLED
                    ? XfCarrierBid.STATUS_DISABLED : XfCarrierBid.STATUS_ENABLED);
            if (bid.getStatus() == XfCarrierBid.STATUS_ENABLED) {
                checkOverlap(bid.getLineId(), bid.getCarrierId(), bid.getPriceUnit(),
                        bid.getValidFrom(), bid.getValidTo(), bid.getId(), bid.getLineName());
            }
            // 中标标记只由中标接口维护，编辑时保留库内值
            bid.setAwarded(exists.getAwarded());
            bid.setAwardTime(exists.getAwardTime());
            bid.setUpdateBy(operator);
            bid.setUpdateTime(now);
            updateById(bid);
        }
        return bid;
    }

    @Override
    public IPage<XfCarrierBid> page(Integer page, Integer pageSize, Long lineId, Long carrierId,
                                    Integer priceUnit, Integer status) {
        int p = page == null || page < 1 ? 1 : page;
        int ps = pageSize == null || pageSize < 1 ? 10 : pageSize;
        LambdaQueryWrapper<XfCarrierBid> wrapper = new LambdaQueryWrapper<XfCarrierBid>()
                .eq(lineId != null, XfCarrierBid::getLineId, lineId)
                .eq(carrierId != null, XfCarrierBid::getCarrierId, carrierId)
                .eq(priceUnit != null, XfCarrierBid::getPriceUnit, priceUnit)
                .eq(status != null, XfCarrierBid::getStatus, status)
                .orderByDesc(XfCarrierBid::getAwarded)
                .orderByDesc(XfCarrierBid::getCreateTime);
        return page(new Page<>(PageQuery.normalizePage(p, ps), PageQuery.normalizeSize(p, ps)), wrapper);
    }

    @Override
    public boolean changeStatus(Long id, Integer status, Long operator) {
        if (status == null
                || (status != XfCarrierBid.STATUS_ENABLED && status != XfCarrierBid.STATUS_DISABLED)) {
            throw new IllegalArgumentException("非法状态：" + status);
        }
        XfCarrierBid exists = getById(id);
        if (exists == null) {
            throw new IllegalArgumentException("报价记录不存在：" + id);
        }
        LocalDateTime now = LocalDateTime.now();
        if (status == XfCarrierBid.STATUS_ENABLED) {
            XfCarrier carrier = carrierService.getById(exists.getCarrierId());
            String ineligible = eligibilityError(carrier, LocalDate.now());
            if (ineligible != null) {
                throw new IllegalArgumentException(ineligible);
            }
            checkOverlap(exists.getLineId(), exists.getCarrierId(), exists.getPriceUnit(),
                    exists.getValidFrom(), exists.getValidTo(), id, exists.getLineName());
            // 用显式 set 只改状态列：部分字段实体 updateById 会把 ALWAYS 策略的 validFrom/validTo/remark 清空
            return lambdaUpdate()
                    .eq(XfCarrierBid::getId, id)
                    .set(XfCarrierBid::getStatus, XfCarrierBid.STATUS_ENABLED)
                    .set(XfCarrierBid::getUpdateBy, operator)
                    .set(XfCarrierBid::getUpdateTime, now)
                    .update();
        }
        // 停用：若该报价当前中标，同步取消中标标记，避免中标指向停用记录
        boolean wasAwarded = exists.getAwarded() != null && exists.getAwarded() == XfCarrierBid.AWARDED_YES;
        return lambdaUpdate()
                .eq(XfCarrierBid::getId, id)
                .set(XfCarrierBid::getStatus, XfCarrierBid.STATUS_DISABLED)
                .set(wasAwarded, XfCarrierBid::getAwarded, XfCarrierBid.AWARDED_NO)
                .set(wasAwarded, XfCarrierBid::getAwardTime, null)
                .set(XfCarrierBid::getUpdateBy, operator)
                .set(XfCarrierBid::getUpdateTime, now)
                .update();
    }

    @Override
    public Map<String, Object> compare(Long lineId, Integer priceUnit, BigDecimal maxHours) {
        if (lineId == null) {
            throw new IllegalArgumentException("请选择线路");
        }
        int unit = priceUnit == null ? XfCarrierBid.PRICE_UNIT_TRIP : priceUnit;
        if (!isValidPriceUnit(unit)) {
            throw new IllegalArgumentException("非法的计价单位：" + priceUnit);
        }
        XfTransportLine line = transportLineService.getById(lineId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("lineId", lineId);
        result.put("lineName", line == null ? null : line.getName());
        result.put("priceUnit", unit);
        result.put("priceUnitName", XfCarrierBid.priceUnitName(unit));

        LocalDate today = LocalDate.now();
        List<XfCarrierBid> bids = lambdaQuery()
                .eq(XfCarrierBid::getLineId, lineId)
                .eq(XfCarrierBid::getPriceUnit, unit)
                .eq(XfCarrierBid::getStatus, XfCarrierBid.STATUS_ENABLED)
                .list();
        if (bids == null || bids.isEmpty()) {
            result.put("awarded", null);
            result.put("candidates", List.of());
            return result;
        }
        bids.removeIf(b -> !isEffectiveOn(b.getValidFrom(), b.getValidTo(), today));
        if (bids.isEmpty()) {
            result.put("awarded", null);
            result.put("candidates", List.of());
            return result;
        }
        Set<Long> carrierIds = bids.stream().map(XfCarrierBid::getCarrierId).collect(Collectors.toSet());
        Map<Long, XfCarrier> carrierMap = carrierService.listByIds(carrierIds).stream()
                .collect(Collectors.toMap(XfCarrier::getId, c -> c, (a, b) -> a));
        // 承运商不满足严格准入（暂停/黑名单/许可证未登记/已过期）的报价不进候选
        bids.removeIf(b -> eligibilityError(carrierMap.get(b.getCarrierId()), today) != null);
        if (bids.isEmpty()) {
            result.put("awarded", null);
            result.put("candidates", List.of());
            return result;
        }
        // 当前有效中标（在 maxHours 过滤之前取，避免时效上限筛掉中标摘要）
        Map<String, Object> awarded = null;
        for (XfCarrierBid b : bids) {
            if (b.getAwarded() != null && b.getAwarded() == XfCarrierBid.AWARDED_YES) {
                awarded = new LinkedHashMap<>();
                awarded.put("bidId", b.getId());
                awarded.put("carrierId", b.getCarrierId());
                awarded.put("carrierName", b.getCarrierName());
                awarded.put("price", b.getPrice());
                awarded.put("estimatedHours", b.getEstimatedHours());
                awarded.put("validTo", b.getValidTo());
                break;
            }
        }
        result.put("awarded", awarded);

        if (maxHours != null) {
            bids.removeIf(b -> b.getEstimatedHours() == null
                    || b.getEstimatedHours().compareTo(maxHours) > 0);
        }
        Set<Long> remainCarrierIds = bids.stream().map(XfCarrierBid::getCarrierId).collect(Collectors.toSet());
        Map<Long, CarrierKpiMonth> kpiMap = latestKpiMap(remainCarrierIds);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (XfCarrierBid b : bids) {
            CarrierKpiMonth kpi = kpiMap.get(b.getCarrierId());
            XfCarrier c = carrierMap.get(b.getCarrierId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("bidId", b.getId());
            row.put("lineId", b.getLineId());
            row.put("lineName", b.getLineName());
            row.put("carrierId", b.getCarrierId());
            row.put("carrierName", b.getCarrierName());
            row.put("priceUnit", b.getPriceUnit());
            row.put("priceUnitName", XfCarrierBid.priceUnitName(b.getPriceUnit()));
            row.put("price", b.getPrice());
            row.put("estimatedHours", b.getEstimatedHours());
            row.put("validFrom", b.getValidFrom());
            row.put("validTo", b.getValidTo());
            row.put("awarded", b.getAwarded());
            row.put("licenseExpiry", c == null ? null : c.getLicenseExpiry());
            row.put("onTimeRate", kpi == null ? null : kpi.getOnTimeRate());
            row.put("statMonth", kpi == null ? null : kpi.getStatMonth());
            rows.add(row);
        }
        rows.sort(RANK_COMPARATOR);
        int rank = 1;
        for (Map<String, Object> row : rows) {
            row.put("rank", rank);
            row.put("recommended", rank == 1);
            rank++;
        }
        result.put("candidates", rows);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean award(Long id, Long operator) {
        XfCarrierBid bid = getById(id);
        if (bid == null) {
            throw new IllegalArgumentException("报价记录不存在：" + id);
        }
        if (bid.getStatus() == null || bid.getStatus() != XfCarrierBid.STATUS_ENABLED) {
            throw new IllegalArgumentException("报价已停用，不能中标");
        }
        LocalDate today = LocalDate.now();
        if (!isEffectiveOn(bid.getValidFrom(), bid.getValidTo(), today)) {
            throw new IllegalArgumentException("报价不在有效期内，不能中标");
        }
        XfCarrier carrier = carrierService.getById(bid.getCarrierId());
        if (carrier == null) {
            throw new IllegalArgumentException("承运商不存在：" + bid.getCarrierId());
        }
        String ineligible = eligibilityError(carrier, today);
        if (ineligible != null) {
            throw new IllegalArgumentException(ineligible + "，不能中标");
        }
        Integer unit = bid.getPriceUnit() == null ? XfCarrierBid.PRICE_UNIT_TRIP : bid.getPriceUnit();
        LocalDateTime now = LocalDateTime.now();
        // 同线路同计价单位其它中标标记先清除（按线路+单位唯一）
        lambdaUpdate()
                .eq(XfCarrierBid::getLineId, bid.getLineId())
                .eq(XfCarrierBid::getPriceUnit, unit)
                .eq(XfCarrierBid::getAwarded, XfCarrierBid.AWARDED_YES)
                .ne(XfCarrierBid::getId, id)
                .set(XfCarrierBid::getAwarded, XfCarrierBid.AWARDED_NO)
                .set(XfCarrierBid::getAwardTime, null)
                .set(XfCarrierBid::getUpdateBy, operator)
                .set(XfCarrierBid::getUpdateTime, now)
                .update();
        // 只改中标列（显式 set），避免部分实体 updateById 清空 validFrom/validTo/remark
        return lambdaUpdate()
                .eq(XfCarrierBid::getId, id)
                .set(XfCarrierBid::getAwarded, XfCarrierBid.AWARDED_YES)
                .set(XfCarrierBid::getAwardTime, now)
                .set(XfCarrierBid::getUpdateBy, operator)
                .set(XfCarrierBid::getUpdateTime, now)
                .update();
    }

    /**
     * 各承运商最近一期月度绩效（不晚于当前月），无快照不放入。
     */
    private Map<Long, CarrierKpiMonth> latestKpiMap(Set<Long> carrierIds) {
        Map<Long, CarrierKpiMonth> kpiMap = new HashMap<>();
        if (carrierIds == null || carrierIds.isEmpty()) {
            return kpiMap;
        }
        List<CarrierKpiMonth> kpis = carrierKpiMonthMapper.selectList(
                new LambdaQueryWrapper<CarrierKpiMonth>()
                        .in(CarrierKpiMonth::getCarrierId, carrierIds)
                        .le(CarrierKpiMonth::getStatMonth, YearMonth.now().toString())
                        .orderByDesc(CarrierKpiMonth::getStatMonth));
        if (kpis != null) {
            for (CarrierKpiMonth k : kpis) {
                if (k != null && k.getCarrierId() != null) {
                    kpiMap.putIfAbsent(k.getCarrierId(), k);
                }
            }
        }
        return kpiMap;
    }

    /**
     * 启用状态的有效期重叠校验：同线路 + 同承运商 + 同计价单位 + 启用 + 区间相交 → 拒绝（空视为不限）。
     */
    private void checkOverlap(Long lineId, Long carrierId, Integer priceUnit, LocalDate validFrom,
                              LocalDate validTo, Long excludeId, String lineName) {
        int unit = priceUnit == null ? XfCarrierBid.PRICE_UNIT_TRIP : priceUnit;
        List<XfCarrierBid> others = lambdaQuery()
                .eq(XfCarrierBid::getLineId, lineId)
                .eq(XfCarrierBid::getCarrierId, carrierId)
                .eq(XfCarrierBid::getPriceUnit, unit)
                .eq(XfCarrierBid::getStatus, XfCarrierBid.STATUS_ENABLED)
                .ne(excludeId != null, XfCarrierBid::getId, excludeId)
                .list();
        for (XfCarrierBid o : others) {
            if (rangesOverlap(o.getValidFrom(), o.getValidTo(), validFrom, validTo)) {
                String line = StringUtils.isNotBlank(lineName) ? lineName : String.valueOf(lineId);
                throw new IllegalArgumentException(
                        "该承运商在线路「" + line + "」已有同计价单位（" + XfCarrierBid.priceUnitName(unit)
                                + "）且有效期重叠的启用报价，请先停用原报价或调整有效期");
            }
        }
    }

    static boolean isValidPriceUnit(Integer unit) {
        return unit != null && (unit == XfCarrierBid.PRICE_UNIT_TRIP
                || unit == XfCarrierBid.PRICE_UNIT_TON
                || unit == XfCarrierBid.PRICE_UNIT_VOLUME);
    }

    static void validateBid(XfCarrierBid bid) {
        if (bid == null) {
            throw new IllegalArgumentException("报价信息不能为空");
        }
        if (bid.getLineId() == null) {
            throw new IllegalArgumentException("请选择线路");
        }
        if (bid.getCarrierId() == null) {
            throw new IllegalArgumentException("请选择承运商");
        }
        if (bid.getPriceUnit() != null && !isValidPriceUnit(bid.getPriceUnit())) {
            throw new IllegalArgumentException("非法的计价单位：" + bid.getPriceUnit());
        }
        if (bid.getPrice() == null || bid.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("报价必须大于 0");
        }
        if (bid.getEstimatedHours() == null || bid.getEstimatedHours().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("承诺时效必须大于 0");
        }
        if (bid.getEstimatedHours().compareTo(BigDecimal.valueOf(XfCarrierBid.MAX_ESTIMATED_HOURS)) > 0) {
            throw new IllegalArgumentException("承诺时效不能超过 " + XfCarrierBid.MAX_ESTIMATED_HOURS + " 小时");
        }
        if (bid.getValidFrom() != null && bid.getValidTo() != null
                && bid.getValidTo().isBefore(bid.getValidFrom())) {
            throw new IllegalArgumentException("失效日期不能早于生效日期");
        }
    }

    /**
     * 报价在指定日期是否有效（起止日含当日；空=不限）。
     */
    static boolean isEffectiveOn(LocalDate validFrom, LocalDate validTo, LocalDate day) {
        if (day == null) {
            return true;
        }
        if (validFrom != null && day.isBefore(validFrom)) {
            return false;
        }
        if (validTo != null && day.isAfter(validTo)) {
            return false;
        }
        return true;
    }

    /**
     * 两个有效期区间是否相交（空端点视为不限）。
     */
    static boolean rangesOverlap(LocalDate from1, LocalDate to1, LocalDate from2, LocalDate to2) {
        boolean firstEndsBeforeSecondStarts = to1 != null && from2 != null && to1.isBefore(from2);
        boolean secondEndsBeforeFirstStarts = to2 != null && from1 != null && to2.isBefore(from1);
        return !firstEndsBeforeSecondStarts && !secondEndsBeforeFirstStarts;
    }

    /**
     * 竞价严格准入：合作中 + 道路运输许可证号已登记 + 有效期已登记且未过期（到期当天即算过期）。
     *
     * <p>与调度池 {@code XfCarrierServiceImpl.admissionAllowed} 的宽口径（许可证空放行）刻意区分：
     * 竞价/中标只认证照齐全的承运商。返回 null 表示通过，否则返回中文原因。</p>
     */
    static String eligibilityError(XfCarrier carrier, LocalDate today) {
        if (carrier == null) {
            return "承运商不存在";
        }
        String name = StringUtils.isBlank(carrier.getName()) ? "" : "：" + carrier.getName();
        Integer status = carrier.getStatus();
        if (status == null || status != XfCarrier.STATUS_ACTIVE) {
            if (status != null && status == XfCarrier.STATUS_BLACKLIST) {
                return "承运商处于黑名单，不能参与竞价" + name;
            }
            return "承运商已暂停合作，不能参与竞价" + name;
        }
        if (StringUtils.isBlank(carrier.getLicenseNo())) {
            return "承运商未登记道路运输许可证，不能参与竞价" + name;
        }
        if (carrier.getLicenseExpiry() == null) {
            return "承运商未登记道路运输许可证有效期，不能参与竞价" + name;
        }
        if (today == null || !carrier.getLicenseExpiry().isAfter(today)) {
            return "承运商道路运输许可证已过期（有效期至 " + carrier.getLicenseExpiry() + "），不能参与竞价" + name;
        }
        return null;
    }

    /**
     * 承运商是否具备竞价资格（严格准入，见 {@link #eligibilityError}）。
     */
    static boolean eligibleForCompare(XfCarrier carrier, LocalDate today) {
        return eligibilityError(carrier, today) == null;
    }
}
