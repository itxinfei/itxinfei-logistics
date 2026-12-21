package com.itxinfei.logistics.auth.dto;

import lombok.Data;

/**
 * 网点容量视图（《107》§SPEC-4.2 GET /outlet/{id}/capacity）。
 */
@Data
public class OutletCapacityVO {

    private Long id;

    private String name;

    /** 行政层级 1县级 2镇级 3村级 */
    private Integer level;

    /** 经营性质 1自营 2加盟 3合作自提点 4自提柜 5快递代收点 */
    private Integer bizMode;

    /** 最大包裹容量 */
    private Integer capacity;

    /** 当前包裹数 */
    private Integer currentStock;

    /** 库存预警百分比阈值 */
    private Integer alertThreshold;

    /** 使用率（当前数/容量×100），容量为 0 时为 0 */
    private Integer usagePercent;

    /** 是否达到预警线 */
    private Boolean alerted;
}
