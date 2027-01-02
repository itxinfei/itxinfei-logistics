package com.itxinfei.logistics.feign.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 附近自提点 Feign 侧投影（对齐 auth OutletNearbyVO 字段名，《55》§6.20 VLG-02）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class OutletNearbyDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String name;
    private String address;
    private BigDecimal longitude;
    private BigDecimal latitude;
    /** 网点层级（1 省 / 2 市 / 3 村级，《107》） */
    private Integer level;
    /** 经营模式 */
    private Integer bizMode;
    /** 距离（km） */
    private BigDecimal distanceKm;
    /** 服务半径（km） */
    private BigDecimal serviceRadiusKm;
    private String businessHours;
    private String contactName;
    private String contractNumber;
}
