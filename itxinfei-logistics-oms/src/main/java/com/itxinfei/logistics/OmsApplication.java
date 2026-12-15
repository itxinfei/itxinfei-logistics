package com.itxinfei.logistics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 订单履约服务（oms）启动类
 *
 * <p>@EnableFeignClients：本服务原本是纯本地事务、无跨服务调用；
 * 《79》卡 B ② 的理赔超期升级提醒要投站内信、要按角色查收件人，这两项能力都在 auth，
 * 故按 work / dispatch 的同一约定扫描 {@code com.itxinfei.logistics.feign} 包
 * （出站 Same-Token 与 tenantId 透传由 itxinfei-logistics-common 的
 * SameTokenRequestInterceptor 统一处理，无需在本服务重复配置）。</p>
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")
public class OmsApplication {

    public static void main(String[] args) {
        SpringApplication.run(OmsApplication.class, args);
    }

}
