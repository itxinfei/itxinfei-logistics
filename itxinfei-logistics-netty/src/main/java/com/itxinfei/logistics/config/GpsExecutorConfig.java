package com.itxinfei.logistics.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * GPS 异步执行线程池（R-netty-005 / R-netty-015）。
 *
 * <p>把两类「非 IO 但耗时」的工作从关键线程上挪走：</p>
 * <ul>
 *   <li>{@code gpsFrameParseExecutor}：Netty EventLoop 上的报文解析/校验（JSON + 规则校验），
 *       挪到独立线程池，EventLoop 只做收发，避免大流量下事件循环延迟放大；</li>
 *   <li>{@code gpsAnomalyExecutor}：MQ 消费线程上的异常检测（跨服务 Feign + 告警落库 + Redis），
 *       秒级上报下不再逐点同步阻塞消费线程。</li>
 * </ul>
 *
 * <p>两个池都<b>不共用</b> MQ 发送池（{@code RabbitSender}）与 Netty EventLoop：
 * 队列满时快速拒绝并计数（宁可让设备重传/本点跳过检测，也不让 EventLoop 或消费线程被拖住）。</p>
 */
@Configuration
public class GpsExecutorConfig {

    /**
     * 帧解析池：核心 2 / 最大 4 / 队列 500。
     * 解析是轻量 CPU 工作，池子小一些即可；队列满说明流量远超设计水位。
     */
    @Bean(name = "gpsFrameParseExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor gpsFrameParseExecutor() {
        return new ThreadPoolExecutor(
                2, 4, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(500),
                namedDaemonFactory("gps-frame-parse"),
                new ThreadPoolExecutor.AbortPolicy());
    }

    /**
     * 异常检测池：核心 2 / 最大 4 / 队列 1000。
     * 检测含远程调用，允许一定积压；超队列后按点丢弃并计数（异常检测是 best-effort，
     * 漏一次远低于拖垮消费链路的代价）。
     */
    @Bean(name = "gpsAnomalyExecutor", destroyMethod = "shutdown")
    public ThreadPoolExecutor gpsAnomalyExecutor() {
        return new ThreadPoolExecutor(
                2, 4, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(1000),
                namedDaemonFactory("gps-anomaly"),
                new ThreadPoolExecutor.AbortPolicy());
    }

    private static java.util.concurrent.ThreadFactory namedDaemonFactory(String prefix) {
        return r -> {
            Thread t = new Thread(r, prefix + "-" + System.nanoTime());
            t.setDaemon(true);
            return t;
        };
    }
}
