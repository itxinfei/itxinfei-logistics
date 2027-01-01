package com.itxinfei.logistics.DTO.license;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 证照到期提醒 DTO（CMP-01，见《07》§11.9 /《81-CMP 合规实施任务卡》T4）。
 *
 * <p>对外 ID 一律 String；{@code remainingDays} 由服务端按当前日期实时计算，
 * 前端不得自行按字符串推算。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Data
public class LicenseReminderDto implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 提醒 id */
    private String id;

    /** 来源：1 车辆 / 2 司机 */
    private Integer sourceType;

    /** 证照类型：行驶证 / 检验有效期 / 强制报废 / 道路运输证 / 驾驶证 / 从业资格证 */
    private String licenseType;

    /** 证照表 id（base_truck_license 或 base_driver_license） */
    private String licenseId;

    /** 车辆 id 或司机 id */
    private String ownerId;

    /** 车牌号 / 司机姓名（冗余展示，扫描时写入；司机姓名暂缺时可能为空） */
    private String ownerName;

    /** 到期日 */
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate dueDate;

    /** 预警档位：30 / 15 / 7 / 0=已过期 */
    private Integer level;

    /** 状态：0 待处理 / 1 已提醒 / 2 已处理 / 3 换证在途（临时态，Q-X40） */
    private Integer status;

    /** 剩余天数（负数=已过期），服务端实时计算 */
    private Integer remainingDays;

    /** 最近提醒时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime remindTime;

    /** 处理人 */
    private String handleBy;

    /** 处理时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime handleTime;

    /** 处理备注 */
    private String handleRemark;
}
