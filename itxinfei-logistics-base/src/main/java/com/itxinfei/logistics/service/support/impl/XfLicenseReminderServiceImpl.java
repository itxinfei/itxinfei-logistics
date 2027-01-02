package com.itxinfei.logistics.service.support.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.config.BusinessClockAutoConfiguration;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.enums.LicenseReminderStatus;
import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.common.license.LicenseDueCalculator;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.entity.truck.XfTruckLicense;
import com.itxinfei.logistics.entity.user.XfTruckDriverLicense;
import com.itxinfei.logistics.mapper.carrier.XfCarrierMapper;
import com.itxinfei.logistics.mapper.support.XfLicenseReminderMapper;
import com.itxinfei.logistics.mapper.support.XfTruckMaintenanceMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckLicenseMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.mapper.user.XfTruckDriverLicenseMapper;
import com.itxinfei.logistics.service.support.IPdLicenseReminderService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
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
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Slf4j
@Service
public class XfLicenseReminderServiceImpl extends ServiceImpl<XfLicenseReminderMapper, XfLicenseReminder>
        implements IPdLicenseReminderService {

    @Autowired
    private XfTruckLicenseMapper truckLicenseMapper;

    @Autowired
    private XfTruckDriverLicenseMapper driverLicenseMapper;

    @Autowired
    private XfTruckMapper truckMapper;

    /** 维保/保险登记（CMP-03）：到期日来源之一 */
    @Autowired
    private XfTruckMaintenanceMapper truckMaintenanceMapper;

    /** 承运商档案（CAP-01）：道路运输许可证到期日来源 */
    @Autowired
    private XfCarrierMapper carrierMapper;

    /**
     * 业务统一时钟（2026-12-26 拍板 Q-X39）：扫描基准日按东八区取，禁跟随宿主机时区。
     */
    @Autowired
    @Qualifier(BusinessClockAutoConfiguration.BEAN_NAME)
    private Clock bizClock;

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
            boolean wasRenewing = reminder.getStatus() != null
                    && reminder.getStatus() == LicenseReminderStatus.RENEWING;
            reminder.setStatus(LicenseReminderStatus.HANDLED);
            reminder.setHandleBy(operatorId);
            reminder.setHandleTime(LocalDateTime.now());
            reminder.setHandleRemark(StringUtils.isNotBlank(remark)
                    ? remark
                    : (newDueDate != null ? "已登记新到期日 " + newDueDate
                    : (wasRenewing ? "换证申请关闭，未登记新到期日（回退按过期处理）" : null)));
            updateById(reminder);
        });
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void applyRenewal(Long id, Long operatorId, String voucher, Long ownerIdCheck) {
        XfLicenseReminder reminder = getById(id);
        if (reminder == null) {
            throw new IllegalArgumentException("提醒记录不存在: " + id);
        }
        if (ownerIdCheck != null && !ownerIdCheck.equals(reminder.getOwnerId())) {
            throw new IllegalArgumentException("无权操作他人的证照提醒");
        }
        runInTenant(reminder.getTenantId(), () -> {
            Integer status = reminder.getStatus();
            if (status != null && status == LicenseReminderStatus.HANDLED) {
                throw new IllegalArgumentException("该提醒已处理，不能重复提交换证申请");
            }
            reminder.setStatus(LicenseReminderStatus.RENEWING);
            reminder.setHandleBy(operatorId);
            reminder.setHandleTime(LocalDateTime.now());
            reminder.setHandleRemark(StringUtils.isNotBlank(voucher)
                    ? "已提交换证申请，受理凭证/审批单号：" + voucher.trim()
                    : "已提交换证申请");
            updateById(reminder);
        });
    }

    @Override
    public List<XfLicenseReminder> listRenewing() {
        return list(new LambdaQueryWrapper<XfLicenseReminder>()
                .eq(XfLicenseReminder::getStatus, LicenseReminderStatus.RENEWING));
    }

    /**
     * 换证：把新到期日回写到对应证照表的权威字段（旧提醒行不修改，留痕）。
     */
    private void applyNewDueDate(XfLicenseReminder reminder, LocalDate newDueDate) {
        if (LicenseTypes.SOURCE_VEHICLE == reminder.getSourceType()) {
            XfTruckLicense license = truckLicenseMapper.selectById(reminder.getLicenseId());
            if (license == null) {
                throw new IllegalArgumentException("行驶证记录不存在: " + reminder.getLicenseId());
            }
            switch (StringUtils.defaultString(reminder.getLicenseType())) {
                case LicenseTypes.VEHICLE_LICENSE -> license.setValidityPeriod(newDueDate);
                case LicenseTypes.INSPECTION_VALIDITY -> license.setExpirationDate(newDueDate);
                case LicenseTypes.MANDATORY_SCRAP -> license.setMandatoryScrap(newDueDate);
                case LicenseTypes.TRANSPORT_CERTIFICATE -> license.setTransportCertificateValidUntil(newDueDate);
                default -> throw new IllegalArgumentException(
                        "不支持登记新到期日的车辆证照类型: " + reminder.getLicenseType());
            }
            truckLicenseMapper.updateById(license);
            return;
        }
        if (LicenseTypes.SOURCE_DRIVER == reminder.getSourceType()) {
            XfTruckDriverLicense license = driverLicenseMapper.selectById(reminder.getLicenseId());
            if (license == null) {
                throw new IllegalArgumentException("驾驶证记录不存在: " + reminder.getLicenseId());
            }
            switch (StringUtils.defaultString(reminder.getLicenseType())) {
                case LicenseTypes.DRIVER_LICENSE -> license.setLicenseValidUntil(newDueDate);
                case LicenseTypes.QUALIFICATION_CERTIFICATE -> license.setQualificationValidUntil(newDueDate);
                default -> throw new IllegalArgumentException(
                        "不支持登记新到期日的司机证照类型: " + reminder.getLicenseType());
            }
            driverLicenseMapper.updateById(license);
            return;
        }
        if (LicenseTypes.SOURCE_MAINTENANCE == reminder.getSourceType()
                || LicenseTypes.SOURCE_INSURANCE == reminder.getSourceType()) {
            // CMP-03：维保/保险的权威到期日就是登记记录的 next_date，登记新到期日即回写该字段
            XfTruckMaintenance record = truckMaintenanceMapper.selectById(reminder.getLicenseId());
            if (record == null) {
                throw new IllegalArgumentException("维保/保险登记记录不存在: " + reminder.getLicenseId());
            }
            boolean maintenance = LicenseTypes.SOURCE_MAINTENANCE == reminder.getSourceType();
            if (maintenance && !Integer.valueOf(1).equals(record.getType())) {
                throw new IllegalArgumentException("该提醒来源与登记记录类型不符（应为维保）: " + record.getId());
            }
            if (!maintenance && !Integer.valueOf(2).equals(record.getType())) {
                throw new IllegalArgumentException("该提醒来源与登记记录类型不符（应为保险）: " + record.getId());
            }
            record.setNextDate(newDueDate);
            truckMaintenanceMapper.updateById(record);
            return;
        }
        if (LicenseTypes.SOURCE_CARRIER == reminder.getSourceType()) {
            // CAP-01：承运商道路运输许可证的权威到期日就是 base_carrier.license_expiry
            XfCarrier carrier = carrierMapper.selectById(reminder.getLicenseId());
            if (carrier == null) {
                throw new IllegalArgumentException("承运商记录不存在: " + reminder.getLicenseId());
            }
            XfCarrier update = new XfCarrier();
            update.setId(carrier.getId());
            update.setLicenseExpiry(newDueDate);
            carrierMapper.updateById(update);
            return;
        }
        throw new IllegalArgumentException("未知提醒来源: " + reminder.getSourceType());
    }

    @Override
    public void scanAndRemind(List<Integer> thresholds) {
        LocalDate today = LocalDate.now(bizClock);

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

        // CMP-03：维保下次保养日 / 保险到期日（base_truck_maintenance.next_date）
        List<XfTruckMaintenance> maintenances = truckMaintenanceMapper.selectAllForScan();
        for (XfTruckMaintenance record : maintenances) {
            runInTenant(record.getTenantId(), () -> {
                checkMaintenance(today, thresholds, record, truckPlateMap);
            });
        }

        // CAP-01：承运商道路运输许可证有效期（base_carrier.license_expiry，仅合作中且已登记）
        List<XfCarrier> carriers = carrierMapper.selectAllForScan();
        for (XfCarrier carrier : carriers) {
            runInTenant(carrier.getTenantId(), () -> checkCarrier(today, thresholds, carrier));
        }
        log.info("[证照提醒] 扫描完成: 车辆={} 司机={} 维保/保险={} 承运商={}",
                trucks.size(), drivers.size(), maintenances.size(), carriers.size());
    }

    /**
     * 承运商道路运输许可证到期检查（CAP-01）。
     *
     * <p>来源 5「道路运输许可证」；licenseId 用承运商 id（提醒按承运商档案逐户一条），
     * ownerName 存承运商名称便于列表直接展示。</p>
     */
    private void checkCarrier(LocalDate today, List<Integer> thresholds, XfCarrier carrier) {
        check(today, thresholds, LicenseTypes.SOURCE_CARRIER, LicenseTypes.CARRIER_LICENSE,
                carrier.getId(), carrier.getId(), carrier.getLicenseExpiry(), carrier.getName());
    }

    /**
     * 维保/保险到期检查（CMP-03）。
     *
     * <p>type=1 维保 → 来源 3「维保到期」；type=2 保险 → 来源 4「保险到期」。
     * licenseId 用登记记录 id（同一车辆可有多条维保/保险记录，各自独立到期）。</p>
     */
    private void checkMaintenance(LocalDate today, List<Integer> thresholds, XfTruckMaintenance record,
                                  Map<Long, String> truckPlateMap) {
        if (record.getType() == null || record.getNextDate() == null) {
            return;
        }
        String plate = truckPlateMap.get(record.getTruckId());
        if (record.getType() == 1) {
            check(today, thresholds, LicenseTypes.SOURCE_MAINTENANCE, LicenseTypes.MAINTENANCE_DUE, record.getId(),
                    record.getTruckId(), record.getNextDate(), plate);
        } else if (record.getType() == 2) {
            check(today, thresholds, LicenseTypes.SOURCE_INSURANCE, LicenseTypes.INSURANCE_DUE, record.getId(),
                    record.getTruckId(), record.getNextDate(), plate);
        }
    }

    private void checkVehicle(LocalDate today, List<Integer> thresholds, XfTruckLicense license,
                              Map<Long, String> truckPlateMap) {
        String plate = truckPlateMap.get(license.getTruckId());
        check(today, thresholds, LicenseTypes.SOURCE_VEHICLE, LicenseTypes.VEHICLE_LICENSE, license.getId(), license.getTruckId(),
                license.getValidityPeriod(), plate);
        check(today, thresholds, LicenseTypes.SOURCE_VEHICLE, LicenseTypes.INSPECTION_VALIDITY, license.getId(), license.getTruckId(),
                license.getExpirationDate(), plate);
        check(today, thresholds, LicenseTypes.SOURCE_VEHICLE, LicenseTypes.MANDATORY_SCRAP, license.getId(), license.getTruckId(),
                license.getMandatoryScrap(), plate);
        check(today, thresholds, LicenseTypes.SOURCE_VEHICLE, LicenseTypes.TRANSPORT_CERTIFICATE, license.getId(), license.getTruckId(),
                license.getTransportCertificateValidUntil(), plate);
    }

    private void checkDriver(LocalDate today, List<Integer> thresholds, XfTruckDriverLicense license) {
        // 司机姓名存于 auth 域 sys_user，base 域不跨库取；ownerName 留空，列表回退展示 ownerId
        check(today, thresholds, LicenseTypes.SOURCE_DRIVER, LicenseTypes.DRIVER_LICENSE, license.getId(), license.getDriverId(),
                license.getLicenseValidUntil(), null);
        check(today, thresholds, LicenseTypes.SOURCE_DRIVER, LicenseTypes.QUALIFICATION_CERTIFICATE, license.getId(), license.getDriverId(),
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
     *   <li>有记录且同到期日、未处理 → 刷新提醒时间，并按需原地升级档位（Q-X38）；</li>
     *   <li>其余 → 跳过（避免重复打扰）。</li>
     * </ul>
     */
    void upsert(int sourceType, String licenseType, Long licenseId, Long ownerId,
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
            // 同到期日、未处理：档位随剩余天数升档原地升级（Q-X38）。
            // 原实现只刷提醒时间/状态，level 永不升级，30→15→7 分档形同失效。
            boolean escalate = existing.getLevel() == null || existing.getLevel() != level;
            if (escalate && existsOtherRowWithLevel(existing, level)) {
                // uk_tenant_source_type_level 含 level：同证照同档位已有历史行
                // （如上次换证周期留下的已处理行）时不上调，避免撞唯一键；仅刷新提醒时间
                log.warn("[证照提醒] 档位升级跳过（同档位历史行已存在）: licenseId={} targetLevel={}",
                        licenseId, level);
                escalate = false;
            }
            if (escalate) {
                existing.setLevel(level);
            }
            // 「换证在途」为临时态，扫描不得覆盖（Q-X40）：仅 PENDING 提升为已提醒；
            // 在途保留原状态，只刷新提醒时间与档位
            if (existing.getStatus() != null
                    && existing.getStatus() == LicenseReminderStatus.RENEWING) {
                existing.setStatus(LicenseReminderStatus.RENEWING);
            } else {
                existing.setStatus(LicenseReminderStatus.REMINDED);
            }
            existing.setRemindTime(now);
            updateById(existing);
        }
    }

    /**
     * 同键（租户 / 来源 / 证照类型 / 证照）下是否已存在其它记录占用目标档位。
     *
     * <p>用于档位升级绕开 {@code uk_tenant_source_type_level} 冲突；租户为空的历史行按 IS NULL 匹配。</p>
     */
    private boolean existsOtherRowWithLevel(XfLicenseReminder current, int level) {
        LambdaQueryWrapper<XfLicenseReminder> wrapper = new LambdaQueryWrapper<XfLicenseReminder>()
                .eq(XfLicenseReminder::getSourceType, current.getSourceType())
                .eq(XfLicenseReminder::getLicenseType, current.getLicenseType())
                .eq(XfLicenseReminder::getLicenseId, current.getLicenseId())
                .eq(XfLicenseReminder::getLevel, level)
                .ne(XfLicenseReminder::getId, current.getId());
        if (current.getTenantId() == null) {
            wrapper.isNull(XfLicenseReminder::getTenantId);
        } else {
            wrapper.eq(XfLicenseReminder::getTenantId, current.getTenantId());
        }
        return count(wrapper) > 0;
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
