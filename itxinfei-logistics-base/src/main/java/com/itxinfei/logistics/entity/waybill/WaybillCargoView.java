package com.itxinfei.logistics.entity.waybill;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 面单渲染用的货物行（读 oms_order_cargo，只取展示字段）
 */
@Data
public class WaybillCargoView {

    /** 货物名称 */
    private String name;

    /** 单位 */
    private String unit;

    /** 数量 */
    private Integer quantity;

    /** 单件重量(kg) */
    private BigDecimal weight;

    /** 总体积(m³) */
    private BigDecimal totalVolume;
}
