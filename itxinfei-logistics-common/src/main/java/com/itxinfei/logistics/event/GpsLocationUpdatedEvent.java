package com.itxinfei.logistics.event;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 实时 GPS 位置更新事件（《89》§4.2 / 《134》AC-2）。
 *
 * <p>发布方：{@code itxinfei-logistics-netty} 的 {@code RabbitGpsTraceConsumer} 落库成功后。
 * 双形态传播：单体走 Spring ApplicationEvent 直接到 web-manager 的 {@code GpsSseBroadcaster}；
 * 微服务版 netty 与 web-manager 分进程，额外经 RabbitMQ {@code xinfei.gps.realtime} 转发后
 * 在 web-manager 侧重新发布 ApplicationEvent，两边业务逻辑完全一致。</p>
 *
 * @param tenantId     归属租户（TCP 入口不可信，消费侧统一回落默认租户）
 * @param truckId      车辆/业务对象 ID（businessId）
 * @param businessType 1=车辆 2=快递员
 * @param lng          经度（WGS84）
 * @param lat          纬度（WGS84）
 * @param speed        速度（km/h，可空）
 * @param direction    方向角（0-360，可空）
 * @param locateTime   设备上报时间
 * @param sequence     消息序列（同车去重/乱序丢弃用，可空）
 * @param licensePlate 车牌号（可空，供前端展示）
 */
public record GpsLocationUpdatedEvent(
        String tenantId,
        Long truckId,
        Integer businessType,
        BigDecimal lng,
        BigDecimal lat,
        BigDecimal speed,
        Integer direction,
        LocalDateTime locateTime,
        Long sequence,
        String licensePlate
) {
}
