package com.itxinfei.logistics.utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * {@link QueueStatsTransport} 的 JDK HttpClient 实现。
 *
 * <p>不走 Feign：RabbitMQ 管理接口是同机中间件的运维面，不是业务服务，
 * 不应进 Nacos 服务发现与业务熔断体系。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class JdkQueueStatsTransport implements QueueStatsTransport {

    /** 连接超时（秒） */
    private static final int CONNECT_TIMEOUT_SECONDS = 3;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
            .build();

    @Override
    public String get(String url, String authorization, int timeoutMs) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(Math.max(1000, timeoutMs)))
                .header("Authorization", authorization)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                // 不把响应体打进异常：401 时 body 可能回显账号线索
                throw new IllegalStateException("RabbitMQ 管理接口返回 HTTP " + response.statusCode());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("RabbitMQ 管理接口调用被中断", e);
        } catch (Exception e) {
            throw new IllegalStateException("RabbitMQ 管理接口不可达：" + e.getMessage(), e);
        }
    }
}
