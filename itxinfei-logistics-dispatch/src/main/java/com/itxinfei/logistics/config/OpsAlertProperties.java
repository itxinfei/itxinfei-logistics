package com.itxinfei.logistics.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 运维告警扫描配置（MON-03 最小可观测，《135》§0.3 B 组）。
 *
 * <p>绑定前缀 {@code xinfei.ops.alert}，默认值即 dev 可用口径；
 * 连接 RabbitMQ 管理接口的账号与 AMQP 同源（dev 唯一管理员 {@code xf}，见《57》§1）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
@Component
@ConfigurationProperties(prefix = "xinfei.ops.alert")
public class OpsAlertProperties {

    /** 总开关；关闭后任务只回执跳过，不探测任何依赖 */
    private boolean enabled = true;

    /** 队列积压阈值（ready + unacked 达到即告警） */
    private int queueReadyThreshold = 200;

    /** 待发箱「长时间未发出」小时数（status=0 且创建早于该时长） */
    private int outboxStuckHours = 6;

    /** 磁盘使用率告警阈值（百分比，0 表示不检查磁盘） */
    private int diskUsagePercent = 90;

    /** 告警接收角色码，逗号分隔；角色下无人时 auth 侧回退 ADMIN */
    private String alertRoleCodes = "ADMIN";

    /** RabbitMQ 管理接口根地址（不带尾斜杠） */
    private String rabbitManagementUrl = "http://192.168.20.88:15672";

    /** 管理接口账号 */
    private String rabbitManagementUsername = "xf";

    /** 管理接口口令 */
    private String rabbitManagementPassword = "123456";

    /** 管理接口超时（毫秒） */
    private int rabbitManagementTimeoutMs = 5000;
}
