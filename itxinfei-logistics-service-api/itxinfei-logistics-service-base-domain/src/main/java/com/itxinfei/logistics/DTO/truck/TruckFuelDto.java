package com.itxinfei.logistics.DTO.truck;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

/**
 * 车辆油耗登记 DTO（《79》卡 E ① RPT-02）。
 *
 * <p>mileage 为统计区间内的行驶里程（百公里油耗分母），必须 > 0。</p>
 */
@Data
public class TruckFuelDto implements Serializable {
    private static final long serialVersionUID = 1L;

    /** id */
    private String id;

    /** 车辆 base_truck.id */
    private String truckId;

    /** 车牌号（列表展示冗余，由 base 查询时批量补齐） */
    private String truckPlate;

    /** 统计日期（加油日/结算日） */
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate fuelDate;

    /** 本次区间行驶里程(km)，必须 > 0 */
    private BigDecimal mileage;

    /** 加油量(L) */
    private BigDecimal fuelVolume;

    /** 油费金额(元) */
    private BigDecimal amount;

    /** 来源：1手工登记 2OBD(预留) 3油卡(预留) */
    private Integer source;

    /** 备注 */
    private String remark;
}
