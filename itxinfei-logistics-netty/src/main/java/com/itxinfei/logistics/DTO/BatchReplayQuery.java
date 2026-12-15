package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 多车批量轨迹回放查询条件（《79》卡 H-7 / MON-01 批量回放）
 *
 * <p>与单车 {@code GET /trace/replay} 的区别：本查询按"时间段 + 车辆集合"取数，
 * 供管理端把多辆车画在同一张地图上对比，用于事故复盘/异常追踪。</p>
 *
 * <p>为什么要限车辆数与点数：一次回放 50 台车 × 8 小时轨迹，浏览器画不动、
 * 服务端也会把内存打满。所以由调用方给上限，服务端再夹紧（见 controller）。</p>
 */
@Data
@Schema(description = "多车批量轨迹回放查询条件")
public class BatchReplayQuery {

    /** 车辆ID集合（businessId = 车辆主键 id） */
    @Schema(description = "车辆ID集合")
    private List<Long> businessIds;

    /** 类型别名：truck / courier，缺省 truck */
    @Schema(description = "类型别名 truck/courier，缺省 truck")
    private String type;

    /** 时间段起点（含）；为空表示不限 */
    @Schema(description = "上报时间起点（含）")
    private LocalDateTime startTime;

    /** 时间段终点（含）；为空表示不限 */
    @Schema(description = "上报时间终点（含）")
    private LocalDateTime endTime;

    /** 每车最多返回的点数（服务端夹紧到 1~2000，缺省 500） */
    @Schema(description = "每车最多返回点数，缺省 500，上限 2000")
    private Integer pointsPerVehicle;
}
