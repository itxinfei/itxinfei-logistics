package com.itxinfei.logistics.listener;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.config.RabbitConfig;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 微服务版实时 GPS 跨进程转发（《89》§4.2 / 《134》拍板 4）。
 *
 * <p>单体版 netty 与 web-manager 同进程，由 {@code GpsSseBroadcaster} 直接监听
 * ApplicationEvent，通过 {@code gps.realtime.rabbit.enabled=false} 关闭本转发，避免重复广播；
 * 微服务版默认开启，经独立交换机 {@code xinfei.gps.realtime.exchange} 投到 web-manager。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "gps.realtime.rabbit.enabled", havingValue = "true", matchIfMissing = true)
public class GpsRealtimePublisher {

    @Value("${gps.realtime.rabbit.enabled:true}")
    private boolean enabled;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @EventListener
    public void onLocationUpdated(GpsLocationUpdatedEvent event) {
        if (!enabled || event == null || event.truckId() == null) {
            return;
        }
        try {
            rabbitTemplate.convertAndSend(
                    RabbitConfig.GPS_REALTIME_EXCHANGE,
                    RabbitConfig.GPS_REALTIME_ROUTING_KEY,
                    JSON.toJSONString(event));
        } catch (Exception e) {
            // 广播非关键路径，失败不打断轨迹落库主链路
            log.warn("[GPS实时] RabbitMQ 转发失败: truckId={}, err={}", event.truckId(), e.getMessage());
        }
    }
}
