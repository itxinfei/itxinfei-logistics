package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 人工调整入参（《77》§8.2）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
public class LoadPlanAdjustDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "运输任务ID")
    private Long taskId;

    @Schema(description = "来源 1自动调度 2人工调度")
    private Integer source;

    @Schema(description = "车辆ID")
    private Long truckId;

    @Schema(description = "司机ID")
    private Long driverId;

    @Schema(description = "装车清单（运单条目；含 seq、quantity、weight、volume）")
    private List<Item> items;

    @Data
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        @Schema(description = "运输单ID")
        private String transportOrderId;

        @Schema(description = "订单ID")
        private String orderId;

        @Schema(description = "件数")
        private Integer quantity;

        @Schema(description = "重量 kg")
        private Double weight;

        @Schema(description = "体积 m³")
        private Double volume;

        @Schema(description = "装车顺序")
        private Integer loadSeq;
    }
}
