package com.itxinfei.logistics.auth.dto;

import lombok.Data;

/**
 * 爆仓预警项（《107》§SPEC-4.2 GET /outlet/alert）。
 */
@Data
public class OutletAlertVO {

    private Long id;

    private String name;

    /** 行政层级 1县级 2镇级 3村级 */
    private Integer level;

    /** 所属区县行政区划ID（dict_area.id） */
    private Long countyId;

    private Integer capacity;

    private Integer currentStock;

    private Integer alertThreshold;

    /** 使用率（当前数/容量×100） */
    private Integer usagePercent;
}
