package com.itxinfei.logistics.config;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * GPS 接入链路运行指标（R-netty-021）。
 *
 * <p>背景：超长帧丢弃、校验失败丢帧、连接异常只留一行 warn 日志，线上弱网劣化或恶意打帧
 * 时无法从监控侧及时感知，只能靠人翻日志。这里把关键事件接入 Micrometer
 * （common 已带 spring-boot-starter-actuator + micrometer-registry-prometheus，指标可被
 * {@code /actuator/prometheus} 抓取后按阈值告警），统一挂在 {@code xf.logistics.netty.*} 下。</p>
 *
 * <p>降级口径：actuator/MeterRegistry 未装配时（如纯单测直接 new）计数静默跳过，
 * 绝不因为指标不可用影响上报/丢帧处理主链路。</p>
 */
@Slf4j
@Component
public class GpsMetrics {

    /** 指标名前缀，便于在 Prometheus/Grafana 侧按域聚合 */
    private static final String PREFIX = "xf.logistics.netty.";

    /** actuator 未装配时为 null：所有计数方法自动降级为空操作 */
    @Autowired(required = false)
    private MeterRegistry meterRegistry;

    /** JT808 单帧超过上限仍未见帧尾，整段缓冲被丢弃 */
    public void frameOverlong() {
        increment("frame.overlong");
    }

    /** JT808 转义序列非法，该帧被丢弃 */
    public void frameUnescapeInvalid() {
        increment("frame.unescape-invalid");
    }

    /** JT808 校验码不匹配，该帧被丢弃（弱网/设备缺陷高发信号） */
    public void frameChecksumMismatch() {
        increment("frame.checksum-mismatch");
    }

    /** 通道异常关闭（TCP/JT808 两条链路共用） */
    public void channelError() {
        increment("channel.error");
    }

    /** 读空闲超时主动关连接（僵死连接回收，用于识别重连风暴） */
    public void channelIdleClosed() {
        increment("channel.idle-closed");
    }

    private void increment(String name) {
        MeterRegistry registry = this.meterRegistry;
        if (registry == null) {
            return;
        }
        try {
            // registry.counter(name) 内部按 id 缓存 Meter，重复调用返回同一实例
            registry.counter(PREFIX + name).increment();
        } catch (Exception e) {
            // 指标系统异常不得反噬业务链路
            log.debug("[GPS指标] 计数失败: {}", name, e);
        }
    }
}
