package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class AppCourierQueryDTO {
    @Schema(description = "当前页数")
    private Integer page = 1;
    @Schema(description = "每页条数")
    private Integer pageSize = 10;
    @Schema(description = "状态")
    private Integer status;
    @Schema(description = "搜索条件")
    private String keyword;
    @Schema(description = "任务类型")
    private Integer taskType;
    @Schema(description = "历史时间")
    private String date;
    @Schema(description = "快递员id")
    private String courierId;

    /** 快递员当前定位经度（DIS-01 距离/排序用；不传则不算距离） */
    @Schema(description = "快递员当前定位经度")
    private String lng;

    /** 快递员当前定位纬度（DIS-01 距离/排序用；不传则不算距离） */
    @Schema(description = "快递员当前定位纬度")
    private String lat;

    /** 排序方式：distance=由近到远（须同时传 lng/lat）；其余按创建时间倒序 */
    @Schema(description = "排序方式：distance=由近到远")
    private String sort;

    /** 抢单池范围：网点id（抢单池分页必填，只返回该网点「待人工分配」任务） */
    @Schema(description = "抢单池网点id")
    private Long orgId;
}
