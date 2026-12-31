package com.itxinfei.logistics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 基础服务启动类
 *
 * <p>启用 Feign 仅用于自动化月结（批 2.2）：base 作为 XXL-Job 执行器调用 oms 的批量出账端点，
 * 出站 Same-Token 由 common 的 {@code CommonFeignAutoConfiguration} 统一注入。</p>
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")
public class BaseApplication {
    public static void main(String[] args) {
        SpringApplication.run(BaseApplication.class,args);
    }
}