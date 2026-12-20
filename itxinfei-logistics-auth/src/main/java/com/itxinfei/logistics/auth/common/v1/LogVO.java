package com.itxinfei.logistics.auth.common.v1;

import lombok.Data;

import java.io.Serializable;

/**
 * 操作日志视图（对齐前端 LogItem）。
 */
@Data
public class LogVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String module;
    private String actionType;
    private String title;
    /** 对象类型（URI 资源段，FEAT-023） */
    private String objectType;
    /** 业务对象ID（FEAT-023） */
    private String objectId;
    private String content;
    /** 变更前值快照（FEAT-023） */
    private String beforeValue;
    /** 变更后值快照（FEAT-023） */
    private String afterValue;
    private Long operatorId;
    private String operatorName;
    private String requestUri;
    private String requestMethod;
    private String ip;
    private String region;
    private String device;
    private String browser;
    private String os;
    private Integer status;
    private Integer executionTime;
    private String errorMsg;
    private String createTime;
}
