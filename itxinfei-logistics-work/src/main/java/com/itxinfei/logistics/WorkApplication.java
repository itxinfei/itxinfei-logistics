package com.itxinfei.logistics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableDiscoveryClient
// 签收补偿任务（C2/SIG-006）用 @Scheduled，需显式开启（work 未接入 xxl-job）
@EnableScheduling
// work 域 Feign（work 自身）+ oms OrderFeign 均位于 com.itxinfei.logistics.feign 包；
// 显式启用后 TaskTransportServiceImpl 的 Order/TransportOrder 联动走真实 LB，不再注入 fallback 空转
@EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")
public class WorkApplication {

    public static void main(String[] args) {
        SpringApplication.run(WorkApplication.class, args);
    }

}
