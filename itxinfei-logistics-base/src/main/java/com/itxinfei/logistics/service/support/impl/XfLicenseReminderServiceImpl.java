package com.itxinfei.logistics.service.support.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.enums.LicenseReminderStatus;
import com.itxinfei.logistics.common.license.LicenseDueCalculator;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.entity.truck.XfTruckLicense;
import com.itxinfei.logistics.entity.user.XfTruckDriverLicense;
import com.itxinfei.logistics.mapper.support.XfLicenseReminderMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckLicenseMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.mapper.user.XfTruckDriverLicenseMapper;
import com.itxinfei.logistics.service.support.IPdLicenseReminderService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 证照到期提醒服务实现（CMP-01）。
 *
 * <p>扫描口径：证照"是否过期"由权威到期日实时计算，不落 status；换证导致到期日变化时旧记录自动关闭留痕。</p>
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@Slf4j
@Service
public class XfLicenseReminderServiceImpl extends ServiceImpl<XfLicenseReminderMapper, XfLicenseReminder>
        implements IPdLicenseReminderService {

    /** 来源：车辆 */
    private static final int SOURCE_VEHICLE = 1;
    /** 来源：司机 */
    private static final int SOURCE_DRIVER = 2;

    @Autowired
    private XfTruckLicenseMapper truckLicenseMapper;

    @Autowired
    private XfTruckDriverLicenseMapper driverLicenseMapper;

    @Autowired
    private XfTruckMapper truckMapper;

    @Override
    public IPage<XfLicenseReminder> pageByCond(Integer page, Integer pageSize, Integer sourceType,
                                               String licenseType, Integer level, Integer status, Long ownerId) {
        LambdaQueryWrapper<XfLicenseReminder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(sourceType != null, XfLicenseReminder::getSourceType, sourceType)
                .eq(StringUtils.isNotBlank(licenseType), XfLicenseReminder::getLicenseType, licenseType)
                .eq(level != null, XfLicenseReminder::getLevel, level)
                .eq(status != null, XfLicenseReminder::getStatus, status)
                .eq(ownerId != null, XfLicenseReminder::getOwnerId, ownerId)
                .orderByDesc(XfLicenseReminder::getDueDate);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    public List<XfLicenseReminder> listActiveByOwner(Integer sourceType, Long ownerId) {
        LambdaQueryWrapper<XfLicenseReminder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(XfLicenseReminder::getSourceType, sourceType)
                .eq(XfLicenseReminder::getOwnerId, ownerId)
                .ne(XfLicenseReminder::getStatus, LicenseReminderStatus.HANDLED)
                .orderByAsc(XfLicenseReminder::getDueDate);
        return list(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handle(Long id, Long operatorId, String remark, LocalDate newDueDate) {
        XfLicenseReminder reminder = getById(id);
        if (reminder == null) {
            throw new IllegalArgumentException("提醒记录不存在: " + id);
        }
        // 回写证照到期日需按该记录的租户隔离更新（插件只注入 WHERE，实体不含租户条件）
        runInTenant(reminder.getTenantId(), () -> {
            if (newDueDate != null) {
                applyNewDueDate(reminder, newDueDate);
            }
            reminder.setStatus(LicenseReminderStatus.HANDLED);
            reminder.setHandleBy(operatorId);
            reminder.setHandleTime(LocalDateTime.now());
            reminder.setHandleRemark(StringUtils.isNotBlank(remark)
                    ? remark : (newDueDate != null ? "已登记新到期日 " + newDueDate : null));
            updateById(reminder);
        });
    }

    /**
     * 换证：把新到期日回写到对应证照表的权威字段（旧提醒行不修改，留痕）。
     */
    private void applyNewDueDate(XfLicenseReminder reminder, LocalDate newDueDate) {
        if (SOURCE_VEHICLE == reminder.getSourceType()) {
            XfTruckLicense license = truckLicenseMapper.selectById(reminder.getLicenseId());
            if (license == null) {
                throw new IllegalArgumentException("行驶证记录不存在: " + reminder.getLicenseId());
            }
            switch (StringUtils.defaultString(reminder.getLicenseType())) {
                case "行驶证" -> license.setValidityPeriod(newDueDate);
                case "检验有效期" -> license.setExpirationDate(newDueDate);
                case "强制报废" -> license.setMandatoryScrap(newDueDate);
                case "道路运输证" -> license.setTransportCertificateValidUntil(newDueDate);
                default -> throw new IllegalArgumentException(
                        "不支持登记新到期日的车辆证照类型: " + reminder.getLicenseType());
            }
            truckLicenseMapper.updateById(license);
            return;
        }
        if (SOURCE_DRIVER == reminder.getSourceType()) {
            XfTruckDriverLicense license = driverLicenseMapper.selectById(reminder.getLicenseId());
            if (license == null) {
                throw new IllegalArgumentException("驾驶证记录不存在: " + reminder.getLicenseId());
            }
            switch (StringUtils.defaultString(reminder.getLicenseType())) {
                case "驾驶证" -> license.setLicenseValidUntil(newDueDate);
                case "从业资格证" -> license.setQualificationValidUntil(newDueDate);
                default -> throw new IllegalArgumentException(
                        "不支持登记新到期日的司机证照类型: " + reminder.getLicenseType());
            }
            driverLicenseMapper.updateById(license);
            return;
        }
        throw new IllegalArgumentException("未知提醒来源: " + reminder.getSourceType());
    }

    @Override
    public void scanAndRemind(List<Integer> thresholds) {
        LocalDate today = LocalDate.now();

        List<XfTruckLicense> trucks = truckLicenseMapper.selectAllForScan();
        // 车牌冗余展示：一次跨租户取回，避免逐条查询（id 全局唯一，直接扁平映射）
        Map<Long, String> truckPlateMap = loadTruckPlateMap();
        for (XfTruckLicense license : trucks) {
            runInTenant(license.getTenantId(), () -> {
                checkVehicle(today, thresholds, license, truckPlateMap);
            });
        }

        List<XfTruckDriverLicense> drivers = driverLicenseMapper.selectAllForScan();
        for (XfTruckDriverLicense license : drivers) {
            runInTenant(license.getTenantId(), () -> {
                checkDriver(today, thresholds, license);
            });
        }
        log.info("[证照提醒] 扫描完成: 车辆={} 司机={}", trucks.size(), drivers.size());
    }

    private void checkVehicle(LocalDate today, List<Integer> thresholds, XfTruckLicense license,
                              Map<Long, String> truckPlateMap) {
        String plate = truckPlateMap.get(license.getTruckId());
        check(today, thresholds, SOURCE_VEHICLE, "行驶证", license.getId(), license.getTruckId(),
                license.getValidityPeriod(), plate);
        check(today, thresholds, SOURCE_VEHICLE, "检验有效期", license.getId(), license.getTruckId(),
                license.getExpirationDate(), plate);
        check(today, thresholds, SOURCE_VEHICLE, "强制报废", license.getId(), license.getTruckId(),
                license.getMandatoryScrap(), plate);
        check(today, thresholds, SOURCE_VEHICLE, "道路运输证", license.getId(), license.getTruckId(),
                license.getTransportCertificateValidUntil(), plate);
    }

    private void checkDriver(LocalDate today, List<Integer> thresholds, XfTruckDriverLicense license) {
        // 司机姓名存于 auth 域 sys_user，base 域不跨库取；ownerName 留空，列表回退展示 ownerId
        check(today, thresholds, SOURCE_DRIVER, "驾驶证", license.getId(), license.getDriverId(),
                license.getLicenseValidUntil(), null);
        check(today, thresholds, SOURCE_DRIVER, "从业资格证", license.getId(), license.getDriverId(),
                license.getQualificationValidUntil(), null);
    }

    /**
     * 单个证照到期日 → 命中档位则落库/更新提醒。
     */
    private void check(LocalDate today, List<Integer> thresholds, int sourceType, String licenseType,
                       Long licenseId, Long ownerId, LocalDate dueDate, String ownerName) {
        if (dueDate == null) {
            return;
        }
        long remainingDays = LicenseDueCalculator.remainingDays(dueDate, today);
        int level = LicenseDueCalculator.levelOf(remainingDays, thresholds);
        // 不提前 return：即使新到期日已超出阈值（NO_REMINDER），也要先把同键旧提醒置已处理，
        // 否则换证到更远日期时旧提醒会一直挂着（2026-12-09 E2E 实测）
        upsert(sourceType, licenseType, licenseId, ownerId, dueDate, level, ownerName);
    }

    /**
     * 按 (source_type, license_type, license_id, level) 幂等同步：
     * <ul>
     *   <li>有记录且到期日已变（换证）→ 旧记录置已处理留痕；新值超阈值则不再新建；</li>
     *   <li>无记录且命中档位 → 新建（已提醒）；</li>
     *   <li>有记录且同到期日、未处理 → 刷新提醒时间；</li>
     *   <li>其余 → 跳过（避免重复打扰）。</li>
     * </ul>
     */
    private void upsert(int sourceType, String licenseType, Long licenseId, Long ownerId,
                        LocalDate dueDate, int level, String ownerName) {
        LambdaQueryWrapper<XfLicenseReminder> wrapper = new LambdaQueryWrapper<>();
        // 必须带 license_type：同一证照记录下 行驶证/检验有效期 等同档位类型是不同提醒，
        // 漏掉会被误判为同一条（2026-12-09 E2E 实测丢失，唯一键已同步补 type）
        // 不按 level 过滤：同一证照类型同时只应有一条当前提醒；换证后档位可能变化
        // （如 7→NO_REMINDER），带 level 查会漏掉旧记录导致关不掉（2026-12-09 E2E 实测）
        wrapper.eq(XfLicenseReminder::getSourceType, sourceType)
                .eq(XfLicenseReminder::getLicenseType, licenseType)
                .eq(XfLicenseReminder::getLicenseId, licenseId)
                .orderByDesc(XfLicenseReminder::getId)
                .last("LIMIT 1");
        XfLicenseReminder existing = getOne(wrapper);
        LocalDateTime now = LocalDateTime.now();

        boolean changed = existing != null && !dueDate.equals(existing.getDueDate());
        if (changed) {
            existing.setStatus(LicenseReminderStatus.HANDLED);
            existing.setHandleTime(now);
            existing.setHandleRemark("换证后到期日变更，系统自动关闭");
            updateById(existing);
        }
        if (level == LicenseDueCalculator.NO_REMINDER) {
            // 新日期已超阈值：仅关闭旧提醒，不再新建
            return;
        }
        if (existing == null || changed) {
            saveReminder(sourceType, licenseType, licenseId, ownerId, dueDate, level, ownerName, now);
            return;
        }
        if (existing.getStatus() != null
                && existing.getStatus() != LicenseReminderStatus.HANDLED) {
            existing.setStatus(LicenseReminderStatus.REMINDED);
            existing.setRemindTime(now);
            updateById(existing);
        }
    }

    private void saveReminder(int sourceType, String licenseType, Long licenseId, Long ownerId,
                              LocalDate dueDate, int level, String ownerName, LocalDateTime now) {
        XfLicenseReminder reminder = new XfLicenseReminder();
        // 显式落租户：base 多租户插件只往 WHERE 注入 tenant_id，不负责 insert 填充；
        // 实体声明了 tenantId 字段，若留 null 会插入 NULL 撞 NOT NULL（2026-10-10 同类隐患）
        reminder.setTenantId(TenantContextHolder.getTenantId());
        reminder.setSourceType(sourceType);
        reminder.setLicenseType(licenseType);
        reminder.setLicenseId(licenseId);
        reminder.setOwnerId(ownerId);
        reminder.setOwnerName(ownerName);
        reminder.setDueDate(dueDate);
        reminder.setLevel(level);
        reminder.setStatus(LicenseReminderStatus.REMINDED);
        reminder.setRemindTime(now);
        try {
            save(reminder);
        } catch (DuplicateKeyException e) {
            // 定时任务多实例并发扫描撞唯一键：提醒已由并发方建好，跳过不重复打扰
            log.info("[证照提醒] 并发写入触发唯一键（已存在，跳过）: sourceType={}, licenseType={}, licenseId={}",
                    sourceType, licenseType, licenseId);
        }
    }

    private void runInTenant(Long tenantId, Runnable action) {
        try {
            TenantContextHolder.setTenantId(tenantId);
            action.run();
        } finally {
            TenantContextHolder.clear();
        }
    }

    /**
     * 车辆 id → 车牌号（扫描时冗余到提醒记录，列表直接展示）。
     */
    private Map<Long, String> loadTruckPlateMap() {
        Map<Long, String> map = new HashMap<>();
        for (XfTruck truck : truckMapper.selectIdAndPlateAll()) {
            if (truck.getId() != null && StringUtils.isNotBlank(truck.getLicensePlate())) {
                map.put(truck.getId(), truck.getLicensePlate());
            }
        }
        return map;
    }
}
