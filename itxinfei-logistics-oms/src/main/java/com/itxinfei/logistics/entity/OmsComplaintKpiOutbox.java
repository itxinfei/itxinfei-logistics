package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 工单关闭 → 司机 KPI 即时回写本地消息表（C19，《86》§7.3 第 6 项）。
 *
 * <p>与工单关闭同事务落库，Job 幂等消费后调用 work 侧 rebuild（覆盖式），
 * 与月末 rebuild 共用同一统计 SQL，避免两边口径抵消或重复累加。</p>
 */
@Data
@TableName("oms_complaint_kpi_outbox")
public class OmsComplaintKpiOutbox implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final int PENDING = 0;
    public static final int DONE = 1;
    public static final int FAILED = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;
    private Long complaintId;
    private Long driverId;
    /** 统计月份 yyyy-MM */
    private String statMonth;
    private Integer status;
    private Integer retryCount;
    private String lastError;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
