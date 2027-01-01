package com.itxinfei.logistics.utils;

/**
 * RabbitMQ 管理接口的最小传输抽象（MON-03 最小可观测）。
 *
 * <p>抽成接口只为可单测：真实实现走 JDK {@code HttpClient}，
 * 单测里换成返回固定 JSON 的假实现，不需要起 broker 或打桩静态方法。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public interface QueueStatsTransport {

    /**
     * 发起一次 GET 并返回响应体。
     *
     * @param url           完整 URL
     * @param authorization 已拼好的 {@code Basic xxx} 头值
     * @param timeoutMs     超时（毫秒）
     * @return 响应体字符串
     * @throws IllegalStateException 非 200 或网络异常
     */
    String get(String url, String authorization, int timeoutMs);
}
