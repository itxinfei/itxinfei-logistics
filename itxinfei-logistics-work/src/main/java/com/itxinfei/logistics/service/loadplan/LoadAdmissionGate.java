package com.itxinfei.logistics.service.loadplan;

import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.common.config.BusinessClockAutoConfiguration;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.gps.GpsOnlineFilter;
import com.itxinfei.logistics.common.loadplan.engine.LoadCapacityCalculator;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.feign.carrier.CarrierFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.common.utils.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 人工确认禁派闸口（Q-X43，2026-12-26 拍板选①：拦「禁派/不可用」五项）。
 *
 * <p>背景：自动调度链路在候选装配时会跑 {@link LoadCapacityCalculator#checkVehicleEligibility}，
 * 但人工确认（{@code work LoadPlanServiceImpl#confirm}）此前不重跑车检，形成绕过禁派的敞口。
 * 本闸口在确认入口按 dto.truckId/driverId/carrierId 反查车、司机、证照后，复用
 * {@link LoadCapacityCalculator#checkManualConfirmBan} 判五项：车辆停用、车辆离线、司机不可用、
 * 证件过期（当日即过期）、车辆被占用；命中即拒绝确认并回原因码 guidance。</p>
 *
 * <p><b>不含配载优化项</b>（无车次绑定 / 无发车时间 / 距发车不足最短提前量）：这些是自动装配规则，
 * 人工确认常用于临近发车的临场决策，照搬会把正常业务拦死（拍板选①）。</p>
 *
 * <p><b>取数降级口径与候选装配一致</b>：GPS 在线查询失败视为在线（GpsOnlineFilter 内部降级）；
 * 证照查询异常留空不参与判定（历史数据缺失不得把全部确认打挂）。车辆主档查询失败按「查无此车」处理，
 * 保守拒绝并告警——宁可先拦下要求补数据，也不放过一辆身份不明的车。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Component
public class LoadAdmissionGate {

    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TruckLicenseFeign truckLicenseFeign;
    @Autowired
    private DriverFeign driverFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private CarrierFeign carrierFeign;
    @Autowired
    private GpsOnlineFilter gpsOnlineFilter;
    /**
     * 业务统一时钟（Q-X39）：与扫描侧、装配侧同一基准日。
     */
    @Autowired
    @Qualifier(BusinessClockAutoConfiguration.BEAN_NAME)
    private java.time.Clock bizClock;

    /**
     * 校验通过则正常返回；命中禁派项抛 {@link XfException}（400）。
     *
     * @param truckId   车辆ID（自有车为 base_truck.id；外协为 base_carrier_truck.id），可为 null
     * @param driverId  司机用户ID，可为 null
     * @param carrierId 承运商ID；非 null 表示外协车，按外协口径取数
     * @param occupied  该车辆当前是否已被有效方案占用（由调用方按在途状态查询结果传入）
     */
    public void checkOrThrow(Long truckId, Long driverId, Long carrierId, boolean occupied) {
        // 既无自有车也无外协车：无车可校验（与引擎 NO_TRIP_BINDING 口径一致，不在人工场景拦）
        if (truckId == null && carrierId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(bizClock);
        LoadVehicleCandidate candidate = buildCandidate(truckId, driverId, carrierId, occupied);
        Optional<LoadPlanIssueType> ban = LoadCapacityCalculator.checkManualConfirmBan(candidate, now);
        if (ban.isPresent()) {
            log.warn("[准入闸口] 拒绝确认: truckId={} driverId={} carrierId={} 原因={}({})",
                    truckId, driverId, carrierId, ban.get().name(), ban.get().getGuidance());
            throw new XfException("当前车辆不可派单：" + ban.get().getGuidance(), 400);
        }
    }

    /**
     * 组装候选对象：自有车走 base_truck + GPS + 用户中心；外协走运力池口径（与装配器一致）。
     */
    private LoadVehicleCandidate buildCandidate(Long truckId, Long driverId, Long carrierId, boolean occupied) {
        LoadVehicleCandidate.LoadVehicleCandidateBuilder builder = LoadVehicleCandidate.builder()
                .truckId(truckId)
                .driverId(driverId)
                .carrierId(carrierId)
                .occupied(occupied);

        if (carrierId != null) {
            // 外协口径与自动装配 appendCarrierFallback 对齐：无 GPS 终端视为在线、司机取池内在职、车状态正常
            builder.truckStatus(1).onlineStatus(1).driverStatus(1);
            builder.carrierLicenseExpiry(queryCarrierLicenseExpiry(carrierId));
            return builder.build();
        }

        TruckDto truck = queryTruck(truckId);
        builder.truckStatus(truck == null ? null : truck.getStatus());
        builder.onlineStatus(isOnline(truckId) ? 1 : 0);
        // 未指定司机的确认请求按不可用处理（引擎 DRIVER_UNAVAILABLE 口径）
        builder.driverStatus(driverId == null ? null : (isDriverAvailable(driverId) ? 1 : 0));

        if (truckId != null) {
            List<TruckLicenseDto> licenses = safeList(() ->
                    truckLicenseFeign.listByTruckIds(List.of(String.valueOf(truckId))));
            TruckLicenseDto license = firstMatch(licenses, l -> String.valueOf(truckId).equals(l.getTruckId()));
            if (license != null) {
                builder.validityPeriod(license.getValidityPeriod())
                        .expirationDate(license.getExpirationDate())
                        .mandatoryScrap(license.getMandatoryScrap())
                        .transportCertificateValidUntil(license.getTransportCertificateValidUntil());
            } else {
                log.warn("[准入闸口] 车辆[{}]未查到证照档案，证照项不参与判定", truckId);
            }
        }
        if (driverId != null) {
            List<TruckDriverLicenseDto> driverLicenses = safeList(() ->
                    driverFeign.listDriverLicense(List.of(String.valueOf(driverId))));
            TruckDriverLicenseDto driverLicense = firstMatch(driverLicenses,
                    l -> String.valueOf(driverId).equals(l.getUserId()));
            if (driverLicense != null) {
                builder.licenseValidUntil(driverLicense.getLicenseValidUntil())
                        .qualificationValidUntil(driverLicense.getQualificationValidUntil());
            } else {
                log.warn("[准入闸口] 司机[{}]未查到驾驶证/从业资格证，证照项不参与判定", driverId);
            }
        }
        return builder.build();
    }

    private TruckDto queryTruck(Long truckId) {
        try {
            return truckFeign.fineById(String.valueOf(truckId));
        } catch (Exception e) {
            log.warn("[准入闸口] 车辆[{}]档案查询失败，按查无此车处理: {}", truckId, e.getMessage());
            return null;
        }
    }

    /** 车辆在线判定复用 common 的 GpsOnlineFilter（与候选装配同一口径）。 */
    private boolean isOnline(Long truckId) {
        Set<String> online = gpsOnlineFilter.onlineTruckIds(
                truckId == null ? Collections.emptySet() : Set.of(String.valueOf(truckId)));
        return truckId != null && online.contains(String.valueOf(truckId));
    }

    private boolean isDriverAvailable(Long driverId) {
        try {
            List<UserDTO> users = userFeign.list(List.of(driverId), null, null, null);
            return users != null && users.stream()
                    .anyMatch(u -> driverId.equals(u.getId()) && Boolean.TRUE.equals(u.getStatus()));
        } catch (Exception e) {
            log.warn("[准入闸口] 司机[{}]状态查询失败，按不可用处理: {}", driverId, e.getMessage());
            return false;
        }
    }

    /** 外协许可证到期日：来自 base 运力池行（该池已按「合作中 + 许可证未过期」过滤，此处用于确认时复核）。 */
    private LocalDate queryCarrierLicenseExpiry(Long carrierId) {
        try {
            Result r = carrierFeign.capacity(null, null, null);
            Object data = r == null ? null : r.get("data");
            if (!(data instanceof List)) {
                return null;
            }
            for (Object o : (List<?>) data) {
                if (!(o instanceof Map)) {
                    continue;
                }
                Map<?, ?> row = (Map<?, ?>) o;
                Long rowCarrierId = toLong(row.get("carrierId"));
                if (rowCarrierId == null || !rowCarrierId.equals(carrierId)) {
                    continue;
                }
                return toLocalDate(row.get("licenseExpiry"));
            }
            log.warn("[准入闸口] 承运商[{}]不在运力池中（可能已停用或许可证过期被移除）", carrierId);
            return null;
        } catch (Exception e) {
            log.warn("[准入闸口] 运力池查询失败，外协证照项不参与判定: {}", e.getMessage());
            return null;
        }
    }

    private static <T> List<T> safeList(java.util.function.Supplier<List<T>> supplier) {
        try {
            List<T> list = supplier.get();
            return list == null ? Collections.emptyList() : list;
        } catch (Exception e) {
            log.warn("[准入闸口] 证照查询失败，该项不参与判定: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private static <T> T firstMatch(List<T> list, java.util.function.Predicate<T> predicate) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        for (T item : list) {
            if (item != null && predicate.test(item)) {
                return item;
            }
        }
        return null;
    }

    private static Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate toLocalDate(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof LocalDate d) {
            return d;
        }
        try {
            return LocalDate.parse(String.valueOf(v));
        } catch (Exception e) {
            log.warn("[准入闸口] 许可证到期日解析失败，不参与判定: {}", v);
            return null;
        }
    }
}
