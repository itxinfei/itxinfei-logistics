package com.itxinfei.logistics.entity.station;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 场站到场签到（FEAT-027）
 *
 * <p>验收：签到后生成到场记录，含时间/车辆/单据。一方案一条（uk_plan），重复签到返回既有记录。</p>
 */
@Data
@TableName("work_station_checkin")
public class StationCheckin implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 配载方案ID work_load_plan.id */
    private Long planId;

    /** 运输任务ID work_task_transport.id */
    private Long taskTransportId;

    /** 车辆ID base_truck.id */
    private Long truckId;

    /** 到场签到时间 */
    private LocalDateTime checkinTime;

    /** 签到人 sys_user.id */
    private Long checkinBy;

    /** 分配的装车口/月台编码 */
    private String dockCode;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
