package com.itxinfei.logistics.entity.user;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 司机（员工资料，登录账号为 sys_user）
 */
@Data
@TableName("base_truck_driver")
public class XfTruckDriver {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;


    /** 关联账号 sys_user.id */
    private Long userId;

    /** 所属车队ID */
    private Long fleetId;

    /** 年龄 */
    private Integer age;

    /** 驾龄 */
    private Integer drivingAge;

    /**
     * 在岗状态（CAP-02 / C14b）：1 在岗 0 离岗，默认 1。
     *
     * <p>与 sys_user.status（账号可用）是两个维度：账号正常但人今天不当班时置 0，
     * 调度配载读到 duty_status=0 剔除该司机名下车辆（原因码 DRIVER_OFF_DUTY）。</p>
     */
    private Integer dutyStatus;

    /** 照片 */
    private String picture;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
