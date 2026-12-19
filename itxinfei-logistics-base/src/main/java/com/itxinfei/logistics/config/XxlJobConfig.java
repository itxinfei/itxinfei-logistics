package com.itxinfei.logistics.config;

import com.xxl.job.core.executor.impl.XxlJobSpringExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * XXL-Job 执行器配置（itxinfei-logistics-base，CMP 证照提醒扫描接入）。
 *
 * <p>admin 控制台：http://192.168.20.88:8086（admin/123456）；执行器 appname 默认 {@code xinfei-base}，
 * 需在控制台建执行器分组并按 {@code licenseReminderScanTask} 配置任务，见《56-中间件信息总表》。</p>
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@Slf4j
@Configuration
public class XxlJobConfig {

    @Value("${xxl.job.admin.addresses:http://192.168.20.88:8086}")
    private String adminAddresses;

    @Value("${xxl.job.accessToken:itxinfei_logistics_job_token_2026}")
    private String accessToken;

    @Value("${xxl.job.executor.appname:xinfei-base}")
    private String appname;

    @Value("${xxl.job.executor.address:}")
    private String address;

    @Value("${xxl.job.executor.ip:}")
    private String ip;

    @Value("${xxl.job.executor.port:9998}")
    private int port;

    @Value("${xxl.job.executor.logpath:${user.home}/logs/xxl-job/itxinfei-logistics-base}")
    private String logPath;

    @Value("${xxl.job.executor.logretentiondays:7}")
    private int logRetentionDays;

    @Bean
    public XxlJobSpringExecutor xxlJobExecutor() {
        log.info("[XXL-Job] 初始化执行器 appname={} admin={} port={}", appname, adminAddresses, port);
        XxlJobSpringExecutor executor = new XxlJobSpringExecutor();
        executor.setAdminAddresses(adminAddresses);
        executor.setAppname(appname);
        executor.setAddress(address);
        executor.setIp(ip);
        executor.setPort(port);
        executor.setAccessToken(accessToken);
        executor.setLogPath(logPath);
        executor.setLogRetentionDays(logRetentionDays);
        return executor;
    }
}
