package com.itxinfei.logistics.client;

import cn.dev33.satoken.same.SaSameUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * M7 轨迹纠偏的段间路线客户端（《93》§SPEC-3.5，调 web-manager 内部批量端点）。
 *
 * <p><b>为什么另起一个客户端</b>：轨迹沿道路是「抽稀后相邻两点」的高频调用，
 * 与 GPS 到场判定不同源；且 {@code /internal/geo/driving-route/batch} 需要 Same-Token 凭证，
 * 和 {@link WorkTaskTransportClient} 同一出站口径。批量上限 10、调用方自行分批。</p>
 *
 * <p><b>限流</b>：JDK 手写令牌桶 5 次/秒（规格 §SPEC-3.5 的 Resilience4j 口径；netty 不引
 * resilience4j/guava，与 RouteClient 的本地固定窗口限流同思路）。为什么必须限流：
 * 一次回放可能有上百段，不限流会瞬间打满 web-manager 内部批量的串行处理与百度配额。</p>
 *
 * <p><b>失败语义</b>：HTTP/解析异常返回全 null 列表（长度与入参一致），由调用方对每段降级直线；
 * 不做重试——同一次回放里重试只会重复消耗配额。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class GeoRouteBatchClient {

    /** itxinfei-logistics-web-manager 在 Nacos 的服务名 */
    private static final String SERVICE_NAME = "itxinfei-logistics-web-manager";

    /** 单次批量上限（web-manager 内部端点与公开端点同口径） */
    public static final int MAX_BATCH_SIZE = 10;

    /** 令牌桶速率（次/秒，规格 §SPEC-3.5） */
    private static final double PERMITS_PER_SECOND = 5.0;

    /** 段间缓存精度：0.0001°≈11m（RouteCacheKey.PRECISION_SEGMENT） */
    public static final int SEGMENT_PRECISION = 4;

    /** 单批调用读超时（毫秒）：超时即整批返回 null，由调用方降级直线 */
    private static final int READ_TIMEOUT_MS = 5000;

    /** 一段路线的结果：点为 BD09（可直接喂管理端百度底图）；error 非空表示该段取路失败 */
    public record SegmentResult(List<List<Double>> points, boolean fallback, String error) {

        public static SegmentResult of(List<List<Double>> points, boolean fallback) {
            return new SegmentResult(points, fallback, null);
        }

        public static SegmentResult failed(String error) {
            return new SegmentResult(null, true, error);
        }
    }

    private final DiscoveryClient discoveryClient;

    private final RestTemplate restTemplate;

    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final TokenBucket rateLimiter = new TokenBucket(PERMITS_PER_SECOND, PERMITS_PER_SECOND);

    public GeoRouteBatchClient(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(READ_TIMEOUT_MS);
        this.restTemplate = new RestTemplate(requestFactory);
        // T-SEC-04：web-manager 的 /internal/** 由 SameTokenAuthInterceptor 保护，出站必须带凭证
        this.restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());
            Long tenantId = TenantContextHolder.getTenantId();
            if (tenantId == null) {
                tenantId = TenantResolver.getTenantId();
            }
            if (tenantId != null && tenantId > 0) {
                request.getHeaders().set(AsyncRequestHeaders.TENANT_ID, String.valueOf(tenantId));
            }
            return execution.execute(request, body);
        });
    }

    /**
     * 批量取段间路线（自动分批，每批 ≤10）。
     *
     * @param segments 抽稀后相邻点对，元素 {from:[lng,lat], to:[lng,lat]}（WGS84）
     * @return 与入参等长的结果列表；整体不可用时全部为 failed（调用方统一降级直线）
     */
    public List<SegmentResult> fetchSegments(List<double[][]> segments) {
        return fetchSegments(segments, MAX_BATCH_SIZE);
    }

    /**
     * 同上，单批对数可指定（默认 {@value #MAX_BATCH_SIZE}；须 ≤ web-manager 端点上限）。
     */
    public List<SegmentResult> fetchSegments(List<double[][]> segments, int maxBatch) {
        int batchLimit = Math.max(1, Math.min(maxBatch, MAX_BATCH_SIZE));
        List<SegmentResult> results = new ArrayList<>(segments.size());
        for (int from = 0; from < segments.size(); from += batchLimit) {
            int to = Math.min(from + batchLimit, segments.size());
            results.addAll(fetchBatch(segments.subList(from, to)));
        }
        return results;
    }

    private List<SegmentResult> fetchBatch(List<double[][]> batch) {
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return allFailed(batch.size(), "Nacos 中无可用 web-manager 实例");
        }
        try {
            rateLimiter.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return allFailed(batch.size(), "限流等待被中断");
        }
        List<Map<String, String>> body = new ArrayList<>(batch.size());
        for (double[][] segment : batch) {
            Map<String, String> pair = new LinkedHashMap<>();
            pair.put("origin", segment[0][0] + "," + segment[0][1]);
            pair.put("destination", segment[1][0] + "," + segment[1][1]);
            body.add(pair);
        }
        URI uri = URI.create(baseUrl + "/internal/geo/driving-route/batch?precision=" + SEGMENT_PRECISION);
        RequestEntity<List<Map<String, String>>> request =
                RequestEntity.method(HttpMethod.POST, uri).contentType(MediaType.APPLICATION_JSON).body(body);
        try {
            String response = restTemplate.exchange(request, String.class).getBody();
            JSONObject json = JSON.parseObject(response);
            Integer code = json == null ? null : json.getInteger("code");
            if (code == null || code != 0) {
                log.warn("[轨迹纠偏] 内部批量路线被拒: body={}", response);
                return allFailed(batch.size(), "内部批量路线返回失败");
            }
            JSONArray data = json.getJSONArray("data");
            List<SegmentResult> results = new ArrayList<>(batch.size());
            for (int i = 0; i < batch.size(); i++) {
                JSONObject item = data == null || i >= data.size() ? null : data.getJSONObject(i);
                if (item == null) {
                    results.add(SegmentResult.failed("批量响应缺少第 " + i + " 项"));
                    continue;
                }
                String itemError = item.getString("error");
                if (itemError != null && !itemError.isBlank()) {
                    results.add(SegmentResult.failed(itemError));
                    continue;
                }
                JSONObject route = item.getJSONObject("route");
                JSONArray polyline = route == null ? null : route.getJSONArray("polylinePoints");
                if (polyline == null || polyline.isEmpty()) {
                    results.add(SegmentResult.failed("路线折线为空"));
                    continue;
                }
                List<List<Double>> points = new ArrayList<>(polyline.size());
                for (int k = 0; k < polyline.size(); k++) {
                    JSONArray point = polyline.getJSONArray(k);
                    if (point != null && point.size() >= 2) {
                        points.add(List.of(point.getDoubleValue(0), point.getDoubleValue(1)));
                    }
                }
                boolean fallback = Boolean.TRUE.equals(item.getBoolean("fallback"))
                        || Boolean.TRUE.equals(route.getBoolean("isFallback"));
                results.add(SegmentResult.of(points, fallback));
            }
            return results;
        } catch (Exception e) {
            log.warn("[轨迹纠偏] 批量路线调用失败（整批降级直线）: {}", e.getMessage());
            return allFailed(batch.size(), e.getMessage());
        }
    }

    private static List<SegmentResult> allFailed(int size, String error) {
        List<SegmentResult> results = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            results.add(SegmentResult.failed(error));
        }
        return results;
    }

    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                log.debug("[轨迹纠偏] Nacos 中无可用的 {} 实例（按降级处理）", SERVICE_NAME);
                return null;
            }
            int index = Math.abs(roundRobinIndex.getAndIncrement()) % instances.size();
            ServiceInstance instance = instances.get(index);
            return "http://" + instance.getHost() + ":" + instance.getPort();
        } catch (Exception e) {
            log.warn("[轨迹纠偏] 从 Nacos 获取 {} 实例失败", SERVICE_NAME, e);
            return null;
        }
    }

    /**
     * 极简令牌桶（无第三方依赖）。
     *
     * <p>速率固定 5 次/秒，桶容量 = 速率（允许一次突发，但回放场景基本是匀速取段）。
     * 不足 1 个令牌时按「补齐所需时间」睡眠，不抛异常打断回放主流程。</p>
     */
    private static final class TokenBucket {

        private final double permitsPerSecond;
        private double storedPermits;
        private long lastRefillNanos;

        private TokenBucket(double permitsPerSecond, double maxPermits) {
            this.permitsPerSecond = permitsPerSecond;
            this.storedPermits = maxPermits;
            this.lastRefillNanos = System.nanoTime();
        }

        private synchronized void acquire() throws InterruptedException {
            while (true) {
                refill();
                if (storedPermits >= 1.0) {
                    storedPermits -= 1.0;
                    return;
                }
                long waitNanos = (long) ((1.0 - storedPermits) / permitsPerSecond * 1_000_000_000L);
                TimeUnit.NANOSECONDS.sleep(Math.max(1L, Math.min(waitNanos, 200_000_000L)));
            }
        }

        private void refill() {
            long now = System.nanoTime();
            double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
            storedPermits = Math.min(permitsPerSecond, storedPermits + elapsedSeconds * permitsPerSecond);
            lastRefillNanos = now;
        }
    }
}
