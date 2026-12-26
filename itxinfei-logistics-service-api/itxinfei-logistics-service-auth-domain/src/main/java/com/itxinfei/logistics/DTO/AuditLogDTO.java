package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;

/**
 * 审计日志上报 DTO（SYS-06 跨服务埋点）：各服务写请求经 Feign 上报 itxinfei-logistics-auth 落 sys_operation_log。
 * tenant_id 由 itxinfei-logistics-auth 租户插件按上报请求头填充，不在此显式传递。
 */
@Data
public class AuditLogDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 日志类型：OPER / LOGIN */
    private String logType;

    /** 模块标识（如 dispatch / manager） */
    private String module;

    /** 动作类型（新增/修改/删除/导出） */
    private String actionType;

    /** 日志标题（module·action） */
    private String title;

    /** 对象类型（URI 资源段，如 orders/customers；FEAT-023） */
    private String objectType;

    /** 业务对象ID（字符串兼容加密 ID/雪花 ID；FEAT-023） */
    private String objectId;

    /** 变更前值快照（JSON/文本，可空；FEAT-023） */
    private String beforeValue;

    /** 变更后值快照（JSON/文本，可空；FEAT-023） */
    private String afterValue;

    private String requestUri;

    private String requestMethod;

    private String ip;

    /** 操作人ID（网关 userid 头） */
    private Long operatorId;

    /** 操作人账号（可空） */
    private String operatorName;

    /** 1 成功 / 0 失败 */
    private Integer status;

    private Integer executionTime;

    private String errorMsg;

    /** 变更内容摘要（2026-12-26 补齐：原 Feign 通道缺该列，恒为空） */
    private String content;

    /** IP 归属地（预留；暂无归属地能力时为空） */
    private String region;

    /** 设备类型（Mobile/PC） */
    private String device;

    /** 浏览器（Edge/Chrome/Firefox/Safari） */
    private String browser;

    /** 操作系统（Windows/macOS/Android/iOS） */
    private String os;
}
