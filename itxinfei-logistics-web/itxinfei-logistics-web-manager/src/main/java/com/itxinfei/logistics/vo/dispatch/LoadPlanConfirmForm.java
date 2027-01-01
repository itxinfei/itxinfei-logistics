package com.itxinfei.logistics.vo.dispatch;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 人工确认配载入参（C8《77》§8.9）
 *
 * <p>前端把预览选中的某一车方案回传，BFF 补齐线路起止机构后转 WORK confirm；
 * WORK 会按真实申报货量重算容量并强校验，前端禁用按钮只是体验优化。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class LoadPlanConfirmForm implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 运输线路ID */
    private Long transportLineId;

    /** 分类记录ID（自动调度回放时可传，人工确认可空） */
    private Long classifyId;

    /** 车次ID */
    private Long tripsId;

    /** 车辆ID */
    private Long truckId;

    /** 司机ID */
    private Long driverId;

    /** 计划发车时间 */
    private LocalDateTime planDepartureTime;

    /** 准载重量 kg（预览快照，WORK 只作展示，容量以货量重算为准） */
    private BigDecimal allowableLoad;

    /** 准载体积 m³ */
    private BigDecimal allowableVolume;

    /** 车厢长 m */
    private BigDecimal measureLong;

    /** 车厢宽 m */
    private BigDecimal measureWidth;

    /** 车厢高 m */
    private BigDecimal measureHigh;

    /** 备注 */
    private String remark;

    /** 配载清单（按装车顺序） */
    private List<Item> orders;

    /**
     * 清单行
     */
    @Data
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 订单ID */
        private Long orderId;

        /** 件数 */
        private Integer quantity;

        /** 重量 kg */
        private BigDecimal weight;

        /** 体积 m³ */
        private BigDecimal volume;
    }
}
