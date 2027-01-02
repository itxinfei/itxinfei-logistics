package com.itxinfei.logistics.DTO.truck;

import java.io.Serializable;
import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

/**
 * 车辆维保/保险最近到期日 DTO（CMP-03③ 配载禁派装配用）。
 *
 * <p>由 {@code GET base/truck-maintenance/latest-due} 返回：每车每类型（1 维保 / 2 保险）
 * 只含最新登记的一条 nextDate；无登记的车辆/类型不出现在结果中，装配侧视为未登记、不拦截。</p>
 */
@Data
public class TruckMaintenanceDueDto implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 车辆 base_truck.id（String 化） */
    private String truckId;

    /** 记录类型：1 维保 → maintenanceDue；2 保险 → insuranceExpire */
    private Integer type;

    /** 下次到期日（权威字段，禁派以此为准） */
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate nextDate;
}
