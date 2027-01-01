package com.itxinfei.logistics.vo.dispatch;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 配载预览结果（C8《77》§9.1 调度看板）
 *
 * <p>只读试算视图：不落库、不改任何状态。前端据此渲染候选车辆卡片、多车拆分方案与异常原因；
 * 用户确认时把选中的 {@link Bin} 回传给 confirm 接口，由 WORK 侧重算容量并强校验。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class LoadPlanPreviewVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 线路ID */
    private Long transportLineId;

    /** 线路名称 */
    private String transportLineName;

    /** 参与试算订单数 */
    private Integer orderCount;

    /** 计划件数 */
    private Integer plannedQuantity;

    /** 计划总重量 kg */
    private BigDecimal plannedWeight;

    /** 计划总体积 m³ */
    private BigDecimal plannedVolume;

    /** 货量是否齐备（不齐时前端必须展示补录入口并禁止自动确认） */
    private Boolean measureComplete;

    /** 引擎判定整体是否可自动配载（无未分配项且无阻断异常） */
    private Boolean feasible;

    /** 多车拆分方案（一车一项） */
    private List<Bin> bins;

    /** 不可行/需注意的原因清单（原因码 + 人话文案 + 关联订单/车辆） */
    private List<Issue> issues;

    /**
     * 单车配载方案
     */
    @Data
    public static class Bin implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 车次ID */
        private Long tripsId;

        /** 车辆ID */
        private Long truckId;

        /** 车牌号 */
        private String licensePlate;

        /** 车型ID */
        private Long truckTypeId;

        /** 车型名称 */
        private String truckTypeName;

        /** 司机ID */
        private Long driverId;

        /** 司机姓名 */
        private String driverName;

        /** 计划发车时间 */
        private LocalDateTime departureTime;

        /** 准载重量 kg */
        private BigDecimal allowableLoad;

        /** 准载体积 m³ */
        private BigDecimal allowableVolume;

        /** 车厢长 m */
        private BigDecimal measureLong;

        /** 车厢宽 m */
        private BigDecimal measureWidth;

        /** 车厢高 m */
        private BigDecimal measureHigh;

        /** 车辆GPS在线：1 在线 0 离线 */
        private Integer onlineStatus;

        /** 车辆在途被占用 */
        private Boolean occupied;

        /** 本车件数 */
        private Integer quantity;

        /** 本车重量 kg */
        private BigDecimal weight;

        /** 本车体积 m³ */
        private BigDecimal volume;

        /** 载重利用率 % */
        private BigDecimal weightUtilization;

        /** 容积利用率 % */
        private BigDecimal volumeUtilization;

        /** 本车订单明细（含订单号/收发货人，按装车顺序） */
        private List<Item> orders;
    }

    /**
     * 方案内订单明细
     */
    @Data
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 订单ID */
        private String orderId;

        /** 寄件人 */
        private String senderName;

        /** 收件人 */
        private String receiverName;

        /** 件数 */
        private Integer quantity;

        /** 重量 kg */
        private BigDecimal weight;

        /** 体积 m³ */
        private BigDecimal volume;
    }

    /**
     * 异常/提示原因
     */
    @Data
    public static class Issue implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 原因码名（如 OVERSIZE_SINGLE_ORDER / MISSING_CARGO_MEASURE） */
        private String typeName;

        /** 处置建议（枚举内置口径，禁前端自造） */
        private String guidance;

        /** 具体人话说明 */
        private String message;

        /** 关联订单ID（车辆类原因为空） */
        private String orderId;

        /** 关联车辆ID（订单类原因为空） */
        private Long truckId;
    }
}
