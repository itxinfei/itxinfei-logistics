package com.itxinfei.logistics.common.loadplan.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 车辆候选（《77》§5.1）
 *
 * <p>由调度侧从车次/车辆/车型/司机批量装配，引擎只做硬约束判定，不做资源查询。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadVehicleCandidate {

    /**
     * 车次 ID
     */
    private Long tripsId;

    /**
     * 车辆 ID
     */
    private Long truckId;

    /**
     * 车型 ID
     */
    private Long truckTypeId;

    /**
     * 司机 ID
     */
    private Long driverId;

    /**
     * 线路 ID
     */
    private Long transportLineId;

    /**
     * 车次发车时间
     */
    private LocalDateTime departureTime;

    /**
     * 预计单程耗时（分钟），来自线路基础数据 base_transport_line.estimatedTime。
     * <p>null 表示未知（时间窗软约束自动跳过，向后兼容老数据）。</p>
     */
    private Integer estimatedTravelMinutes;

    /**
     * P2-⑧ 最晚允许到达时间（epoch minutes）。
     * <p>计算公式：{@code maxArrival = departureTime + estimatedTravel + softBuffer}（单位分钟）。
     * null 表示不封顶（时间窗软约束自动跳过）。</p>
     */
    private Long maxArrivalMinutes;

    /**
     * 准载重量 kg
     */
    private BigDecimal allowableLoad;

    /**
     * 准载体积 m³
     */
    private BigDecimal allowableVolume;

    /**
     * 车厢长 m（P0 展示预留，P1 做 3D）
     */
    private BigDecimal measureLong;

    /**
     * 车厢宽 m
     */
    private BigDecimal measureWidth;

    /**
     * 车厢高 m
     */
    private BigDecimal measureHigh;

    /**
     * 车辆状态（1 正常）
     */
    private Integer truckStatus;

    /**
     * 故障态（CAP-02 / C14b：0 无故障 1 故障中）。
     *
     * <p>与 {@link #truckStatus} 分开：status 是档案启用/禁用（删车走这个），
     * fault 是「车暂时坏了修不了」的运行维度，修好置 0 即可恢复可派。
     * null 视为未登记（不拦截），兼容存量数据与外协车。</p>
     */
    private Integer fault;

    /**
     * GPS 在线状态（沿用调度既有离线禁排班口径，1 视为在线）
     */
    private Integer onlineStatus;

    /**
     * 司机状态（1 正常）
     */
    private Integer driverStatus;

    /**
     * 司机在岗状态（CAP-02 / C14b：1 在岗 0 离岗）。
     *
     * <p>与 {@link #driverStatus}（账号可用状态）是两个维度：
     * 账号可用但人今天不当班（dutyStatus=0）同样不能派。
     * null 视为未登记（不拦截），兼容存量数据与外协司机。</p>
     */
    private Integer dutyStatus;

    // ---- FEAT-007 外协运力标识（carrierId 为空即自有车队，与历史候选完全兼容） ----

    /**
     * 承运商 ID（外协车才有；null=自有车队）
     */
    private Long carrierId;

    /**
     * 承运商名称（仅展示/日志用，如「XX物流」）
     */
    private String carrierName;

    /**
     * 承运商道路运输许可证到期日（base_carrier.license_expiry）。
     * <p>由装配侧填充；null 视为未登记不拦截。引擎把它与车辆/司机证照取最早到期日一并判过期。</p>
     */
    private LocalDate carrierLicenseExpiry;

    /**
     * 是否存在未完成任务/本批次已被预留
     */
    private Boolean occupied;

    // ---- 证照权威到期日（CMP-02 过期禁派；由装配侧从证照表批量填充，缺失视为未登记不拦截） ----

    /** 行驶证有效期至 */
    private LocalDate validityPeriod;

    /** 检验有效期 */
    private LocalDate expirationDate;

    /** 强制报废日期 */
    private LocalDate mandatoryScrap;

    /** 道路运输证有效期至 */
    private LocalDate transportCertificateValidUntil;

    /** 驾驶证有效期至 */
    private LocalDate licenseValidUntil;

    /** 从业资格证有效期至 */
    private LocalDate qualificationValidUntil;

    /**
     * 保险到期日（CMP-03③，base_truck_maintenance type=2 最新登记的 next_date）。
     *
     * <p>由装配侧从维保/保险登记表批量填充，缺失视为未登记不拦截；
     * 保险过期禁派（漏保是运输企业主要合规风险）。保险续保申请在途（RENEWING）
     * 且原到期日未过时豁免、超期未补录恢复禁派——与证照 Q-X40 同机制。</p>
     */
    private LocalDate insuranceExpire;

    /**
     * 维保到期日（CMP-03③，base_truck_maintenance type=1 最新登记的 next_date）。
     *
     * <p>口径同 {@link #insuranceExpire}：过期禁派，续保在途豁免同 Q-X40 机制。</p>
     */
    private LocalDate maintenanceDue;

    /**
     * 「换证在途」的证照类型集合（2026-12-26 拍板 Q-X40）。
     *
     * <p>由装配侧从 {@code base_license_reminder}（status=换证在途）批量填充，元素取
     * {@link com.itxinfei.logistics.common.enums.LicenseTypes} 常量；空/null 视为无在途。</p>
     *
     * <p>引擎只对「该证照自身原到期日尚未过去」的在途项豁免过期判定；
     * 一旦超过原到期日仍未补录新证，回退按过期禁派（见
     * {@code LoadCapacityCalculator#isAnyLicenseExpired}）。</p>
     */
    private Set<String> renewingLicenseTypes;

    // ---- P2-⑤ 货物混装约束 ----

    /** 本车车型允许装的货物类型 ID 列表（来自 base_truck_type_goods 关联表） */
    private List<String> allowedGoodsTypeIds;

    /**
     * 本车允许装的货物类别集合（GENERAL/REFRIGERATED/HAZARDOUS/FRESH/FRAGILE），
     * 由装配侧通过 goodsTypeId → GoodsType.categoryCode 反查填充。
     * <p>null 或空 Set 视为"未配置分类约束"，引擎跳过分类检查（向后兼容老数据）。</p>
     */
    private Set<String> allowedCategories;
}
