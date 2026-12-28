package com.itxinfei.logistics.service.carrier.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.carrier.XfCarrierDriver;
import com.itxinfei.logistics.entity.carrier.XfCarrierTruck;
import com.itxinfei.logistics.mapper.carrier.XfCarrierMapper;
import com.itxinfei.logistics.service.carrier.IPdCarrierService;
import com.itxinfei.logistics.service.carrier.IPdCarrierTruckService;
import com.itxinfei.logistics.service.carrier.IPdCarrierDriverService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 承运商服务实现（DSP-2 第一期）
 */
@Slf4j
@Service
public class XfCarrierServiceImpl extends ServiceImpl<XfCarrierMapper, XfCarrier>
        implements IPdCarrierService {

    @Autowired
    private IPdCarrierTruckService carrierTruckService;

    @Autowired
    private IPdCarrierDriverService carrierDriverService;

    @Override
    public XfCarrier saveCarrier(XfCarrier carrier, Long operator) {
        if (StringUtils.isBlank(carrier.getCode())) {
            throw new IllegalArgumentException("承运商编码不能为空");
        }
        if (StringUtils.isBlank(carrier.getName())) {
            throw new IllegalArgumentException("承运商名称不能为空");
        }
        if (carrier.getSettleType() == null) {
            carrier.setSettleType(XfCarrier.SETTLE_CASH);
        }
        // code 租户内唯一（业务层校验，uk 兜底；逻辑删除后允许复用）
        Long dup = lambdaQuery()
                .eq(XfCarrier::getCode, carrier.getCode())
                .ne(carrier.getId() != null, XfCarrier::getId, carrier.getId())
                .count();
        if (dup != null && dup > 0) {
            throw new IllegalArgumentException("承运商编码已存在：" + carrier.getCode());
        }
        LocalDateTime now = LocalDateTime.now();
        if (carrier.getId() == null) {
            carrier.setStatus(carrier.getStatus() == null ? XfCarrier.STATUS_ACTIVE : carrier.getStatus());
            carrier.setCreateBy(operator);
            carrier.setCreateTime(now);
            try {
                save(carrier);
            } catch (DuplicateKeyException e) {
                // 并发建档被 uk_tenant_code 拦截，转成业务提示而不是 500
                log.info("承运商并发建档触发唯一键: code={}", carrier.getCode());
                throw new IllegalArgumentException("承运商编码已存在：" + carrier.getCode());
            }
        } else {
            XfCarrier exists = getById(carrier.getId());
            if (exists == null) {
                throw new IllegalArgumentException("承运商不存在：" + carrier.getId());
            }
            carrier.setUpdateBy(operator);
            carrier.setUpdateTime(now);
            try {
                updateById(carrier);
            } catch (DuplicateKeyException e) {
                log.info("承运商改编码触发唯一键: id={}, code={}", carrier.getId(), carrier.getCode());
                throw new IllegalArgumentException("承运商编码已存在：" + carrier.getCode());
            }
        }
        return carrier;
    }

    @Override
    public IPage<XfCarrier> page(Integer page, Integer pageSize, String code, String name, Integer status) {
        int p = page == null || page < 1 ? 1 : page;
        // 只保留 PageQuery 统一口径（页大小上限 500），去掉本地 100 的二次封顶（R-base-018）
        int ps = pageSize == null || pageSize < 1 ? 10 : pageSize;
        LambdaQueryWrapper<XfCarrier> wrapper = new LambdaQueryWrapper<XfCarrier>()
                .eq(StringUtils.isNotBlank(code), XfCarrier::getCode, code)
                .like(StringUtils.isNotBlank(name), XfCarrier::getName, name)
                .eq(status != null, XfCarrier::getStatus, status)
                .orderByDesc(XfCarrier::getCreateTime);
        return page(new Page<>(PageQuery.normalizePage(p, ps), PageQuery.normalizeSize(p, ps)), wrapper);
    }

    @Override
    public boolean changeStatus(Long id, Integer status, Long operator) {
        if (status == null
                || (status != XfCarrier.STATUS_ACTIVE
                && status != XfCarrier.STATUS_SUSPENDED
                && status != XfCarrier.STATUS_BLACKLIST)) {
            throw new IllegalArgumentException("非法状态：" + status);
        }
        XfCarrier exists = getById(id);
        if (exists == null) {
            throw new IllegalArgumentException("承运商不存在：" + id);
        }
        XfCarrier update = new XfCarrier();
        update.setId(id);
        update.setStatus(status);
        update.setUpdateBy(operator);
        update.setUpdateTime(LocalDateTime.now());
        return updateById(update);
    }

    /**
     * 运力池查询（FEAT-007 准入口径）。
     *
     * <p>只返回「合作中 + 道路运输许可证未过期」承运商的正常车辆；许可证未登记（null）不拦截，
     * 与引擎侧 {@code LoadCapacityCalculator} 的「缺失视为未登记不拦截」保持一致。
     * 合同到期只做档案预警，不作为准入条件。</p>
     */
    @Override
    public List<Map<String, Object>> capacity(String keyword, Long truckTypeId, BigDecimal minLoad) {
        LocalDate today = LocalDate.now();
        List<XfCarrier> carriers = lambdaQuery()
                .eq(XfCarrier::getStatus, XfCarrier.STATUS_ACTIVE)
                .and(StringUtils.isNotBlank(keyword), w -> w
                        .like(XfCarrier::getName, keyword)
                        .or().like(XfCarrier::getCode, keyword))
                .list();
        // 合作中但许可证已过期的承运商不进运力池（口径见 admissionAllowed）
        carriers.removeIf(c -> !admissionAllowed(c.getLicenseExpiry(), today));
        if (carriers.isEmpty()) {
            return List.of();
        }
        Map<Long, XfCarrier> carrierMap = carriers.stream()
                .collect(Collectors.toMap(XfCarrier::getId, c -> c, (a, b) -> a, LinkedHashMap::new));
        // FEAT-007：随车给出该承运商在职司机池，供调度侧按车分配（无在职司机=不可派）
        Map<Long, List<Map<String, Object>>> driversByCarrier = queryActiveDrivers(carrierMap.keySet());
        // 正常状态挂靠车辆（黑名单/暂停/资质过期承运商的车辆不进池）
        List<XfCarrierTruck> trucks = carrierTruckService.lambdaQuery()
                .in(XfCarrierTruck::getCarrierId, carrierMap.keySet())
                .eq(XfCarrierTruck::getStatus, XfCarrierTruck.STATUS_NORMAL)
                .eq(truckTypeId != null, XfCarrierTruck::getTruckTypeId, truckTypeId)
                .ge(minLoad != null, XfCarrierTruck::getAllowableLoad, minLoad)
                .like(StringUtils.isNotBlank(keyword), XfCarrierTruck::getLicensePlate, keyword)
                .list();
        return trucks.stream().map(t -> {
            XfCarrier carrier = carrierMap.get(t.getCarrierId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId());
            row.put("carrierId", t.getCarrierId());
            row.put("carrierName", carrier == null ? null : carrier.getName());
            row.put("licensePlate", t.getLicensePlate());
            row.put("truckTypeId", t.getTruckTypeId());
            row.put("allowableLoad", t.getAllowableLoad());
            row.put("allowableVolume", t.getAllowableVolume());
            row.put("status", t.getStatus());
            // FEAT-007：把承运商资质到期日一并给到调用方（调度侧硬判定 / 前端展示），
            // 是否过期由调用方按当日判定，避免 base 与 dispatch 各自算日期口径分叉。
            row.put("licenseExpiry", carrier == null ? null : carrier.getLicenseExpiry());
            row.put("contractExpiry", carrier == null ? null : carrier.getContractExpiry());
            row.put("drivers", carrier == null ? List.of() : driversByCarrier.getOrDefault(carrier.getId(), List.of()));
            return row;
        }).collect(Collectors.toList());
    }

    /**
     * 承运商准入判定（FEAT-007，调度池唯一口径）。
     *
     * <p>许可证到期日为空 = 未登记，不拦截（与 {@code LoadCapacityCalculator} 一致）；
     * 非空且<strong>不晚于今日</strong> = 已过期（含到期当日），禁止进入运力池。合同到期日不参与本判定。</p>
     *
     * <p>2026-12-26 拍板 Q-X87：口径由「早于今日才禁」收紧为「当日即禁」，与派车侧
     * {@code LoadCapacityCalculator#isAnyLicenseExpired}（Q-X37）及扫描侧 {@code d≤0→EXPIRED} 对齐，
     * 消除「提醒侧判过期、外协池仍放进」的两套口径。</p>
     *
     * @param licenseExpiry 道路运输许可证到期日，可为 null
     * @param today         基准日期（由调用方传入，便于测试）
     * @return true=允许进池
     */
    static boolean admissionAllowed(LocalDate licenseExpiry, LocalDate today) {
        return licenseExpiry == null || today == null || licenseExpiry.isAfter(today);
    }

    /**
     * 批量查各承运商的在职司机（FEAT-007：调度侧按车分配用）。
     *
     * <p>只取 status=1 正常；查询失败降级为空 Map，装配侧会把这些车当作「无可用司机」不派。</p>
     */
    private Map<Long, List<Map<String, Object>>> queryActiveDrivers(Set<Long> carrierIds) {
        if (carrierIds == null || carrierIds.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            List<XfCarrierDriver> drivers = carrierDriverService.lambdaQuery()
                    .in(XfCarrierDriver::getCarrierId, carrierIds)
                    .eq(XfCarrierDriver::getStatus, XfCarrierDriver.STATUS_NORMAL)
                    .list();
            if (drivers == null || drivers.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
            for (XfCarrierDriver d : drivers) {
                if (d == null || d.getCarrierId() == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", d.getId());
                row.put("name", d.getName());
                row.put("phone", d.getPhone());
                grouped.computeIfAbsent(d.getCarrierId(), k -> new ArrayList<>()).add(row);
            }
            return grouped;
        } catch (Exception e) {
            log.warn("[FEAT-007] 外协在职司机查询失败，运力池车辆按无司机处理: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }
}
