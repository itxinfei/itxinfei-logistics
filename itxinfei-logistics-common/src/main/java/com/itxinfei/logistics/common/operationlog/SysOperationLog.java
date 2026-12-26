package com.itxinfei.logistics.common.operationlog;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作/登录日志实体（全仓唯一真源，表 {@code sys_operation_log}）。
 *
 * <p>2026-12-26 统一：此前 base/oms/work/user/dispatch/auth 六模块各持一份同构实体与 Mapper，
 * 现由本模块（itxinfei-logistics-common）统一持有；各服务经classpath 直接使用，不再各自拷贝。
 * 字段集与建表脚本一致（24 列含 {@code tenant_id}），<b>不增删字段</b>——
 * 表结构变更时必须同步 base 的 {@code OperationLogArchiveTask.COLUMNS}（归档 Job 的权威列清单）。</p>
 *
 * <p>不声明 {@code tenantId}：由 MyBatis-Plus 租户插件按请求上下文注入，实体只负责业务列。</p>
 */
@Data
@TableName("sys_operation_log")
public class SysOperationLog {

    public static final String TYPE_OPER = "OPER";
    public static final String TYPE_LOGIN = "LOGIN";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String logType;

    private String module;

    private String actionType;

    private String title;

    private String objectType;

    private String objectId;

    private String content;

    private String beforeValue;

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

    private LocalDateTime createTime;
}
