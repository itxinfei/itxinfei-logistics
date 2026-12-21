package com.itxinfei.logistics.auth.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 附近网点项（《107》§SPEC-4.2 GET /outlet/nearby）。
 */
@Data
public class OutletNearbyVO {

    private Long id;

    private String name;

    private String address;

    private BigDecimal longitude;

    private BigDecimal latitude;

    /** 行政层级 1县级 2镇级 3村级 */
    private Integer level;

    /** 经营性质 */
    private Integer bizMode;

    /** 距传入坐标的距离（km），由 SQL 计算 */
    private BigDecimal distanceKm;

    private BigDecimal serviceRadiusKm;

    private String businessHours;

    private String contactName;

    /** 联系电话（沿用 sys_org.contract_number） */
    private String contractNumber;
}
