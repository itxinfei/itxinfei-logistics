package com.itxinfei.logistics.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * 下单/末端履约业务计数器（R2 业务指标埋点，《TMS修复计划》§R2）。
 *
 * <p>用 Micrometer 直接打点（不依赖 {@code @Timed} AOP，规避自调用/代理失效）：
 * {@code MeterRegistry} 由 spring-boot-starter-actuator 自动装配（经 itxinfei-logistics-common 传递），
 * Counter 类来自 micrometer-core（随 actuator 传递），无需新增依赖。</p>
 *
 * <p>命名遵循 micrometer 约定：小写点分、无租户标签（租户维度由 Prometheus external_labels / 后续按需加）。
 * 暴露后经 {@code /actuator/prometheus} 输出，前缀 {@code xinfei_*}。</p>
 */
@Component
public class OrderMetrics {

    private final Counter orderCreated;
    private final Counter pickupArrive;
    private final Counter pickupVerify;
    private final Counter deliveredSigned;
    private final Counter deliveredRejected;

    public OrderMetrics(MeterRegistry registry) {
        this.orderCreated = Counter.builder("xinfei.order.created")
                .description("累计下单量（订单成功入库 saveOrder）")
                .register(registry);
        this.pickupArrive = Counter.builder("xinfei.outlet.pickup.arrive")
                .description("自提点入库量（K1 到件扫描成功）")
                .register(registry);
        this.pickupVerify = Counter.builder("xinfei.outlet.pickup.verify")
                .description("自提取件核销量（VLG-03 客户确认取件）")
                .register(registry);
        this.deliveredSigned = Counter.builder("xinfei.order.delivered")
                .tag("outcome", "signed")
                .description("妥投-签收量")
                .register(registry);
        this.deliveredRejected = Counter.builder("xinfei.order.delivered")
                .tag("outcome", "rejected")
                .description("妥投-拒收量")
                .register(registry);
    }

    /** 下单成功入库 */
    public void recordCreated() {
        orderCreated.increment();
    }

    /** 包裹入自提点 */
    public void recordPickupArrive() {
        pickupArrive.increment();
    }

    /** 自提取件核销 */
    public void recordPickupVerify() {
        pickupVerify.increment();
    }

    /** 妥投（签收/拒收） */
    public void recordDelivered(boolean signed) {
        if (signed) {
            deliveredSigned.increment();
        } else {
            deliveredRejected.increment();
        }
    }
}
