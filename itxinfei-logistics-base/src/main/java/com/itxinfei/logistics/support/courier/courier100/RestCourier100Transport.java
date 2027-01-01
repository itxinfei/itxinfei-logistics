package com.itxinfei.logistics.support.courier.courier100;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 快递 100 下单接口的 HTTP 实现：表单 POST，UTF-8。
 *
 * <p>用 JDK 自带 {@link HttpClient}，不引第三方 HTTP 客户端；每次请求单独设超时
 * （{@code xinfei.courier.courier100.timeout-ms}），渠道抖动时尽快失败让调用方回落本地渲染。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Component
public class RestCourier100Transport implements Courier100Transport {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    @Override
    public String post(String url, Map<String, String> form, int timeoutMs) {
        String body = form.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(Math.max(1000, timeoutMs)))
                .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IllegalStateException("快递100 下单接口返回 HTTP " + response.statusCode());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("快递100 下单接口调用被中断", e);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("快递100 下单接口调用失败: " + e.getMessage(), e);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
