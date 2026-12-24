package com.itxinfei.logistics;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 数据聚合服务启动类。
 *
 * <p>定位：为移动端 BFF（web-courier 等）提供跨域聚合查询，当前实现
 * {@code POST /appCourier/page} 快递员取派件任务分页（契约见
 * itxinfei-logistics-service-aggregation-api 的 AppCourierFeign）。</p>
 *
 * <p>2026-12-12：源码自 git 历史 024f568b（pd-aggregation，com.itheima.pinda）恢复并迁移到新模块，
 * 包名/依赖/配置全部对齐现仓库（com.itxinfei.logistics + Spring Boot 4 + JDK25），
 * mapper 复用已按新表口径重写的 src/main/resources/mapper/CourierMapper.xml。</p>
 */
@SpringBootApplication
@EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")
@MapperScan("com.itxinfei.logistics.mapper")
public class AggregationApplication {

    public static void main(String[] args) {
        SpringApplication.run(AggregationApplication.class, args);
    }
}
