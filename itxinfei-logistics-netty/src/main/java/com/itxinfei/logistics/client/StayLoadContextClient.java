package com.itxinfei.logistics.client;

import cn.dev33.satoken.same.SaSameUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.gps.StayLoadCandidate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * itxinfei-logistics-work 停留装卸货上下文客户端（《93》§SPEC-3.6 / M7 第二批）。
 *
 * <p>供 GPS 消费链路给一段停留补上跨域事实：装/卸相位候选（work 任务时间锚点）与
 * 是否落在网点覆盖内（auth 机构坐标，由 work 代查）。</p>
 *
 * <p><b>为什么不引 Feign</b>：netty 的 pom 只依赖 common（不引 service-api/openfeign），
 * 与 {@link WorkTaskTransportClient} 保持同一口径——Nacos {@link DiscoveryClient} 取实例 +
 * JDK {@link RestTemplate} 直连，零新增第三方依赖。</p>
 *
 * <p><b>缓存 30 分钟</b>：同一段停留会被实时链路反复刷新（去重标记 + 更新间隔），
 * 每次都打 work 会把 work 打满；任务相位在一次运输中不变，30 分钟足够。
 * 缓存键含停留起点，新停留必然未命中。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class StayLoadContextClient {

    /** itxinfei-logistics-work 在 Nacos 的服务名 */
    private static final String SERVICE_NAME = "itxinfei-logistics-work";

    /** 上下文缓存 TTL（毫秒）：同一段停留的重复刷新复用 */
    private static final long CONTEXT_CACHE_TTL_MS = 30 * 60 * 1000L;

    /** 缓存容量上限：超出整体清空，避免无界增长 */
    private static final int CONTEXT_CACHE_MAX = 2000;

    /** 出站时间格式：与 work {@code IStayLoadContextService#parseWindowTime} 同一口径 */
    private static final DateTimeFormatter PARAM_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 窗口上下文（work 侧结果） */
    public record WindowContext(List<StayLoadCandidate> candidates, boolean nearStation) {
    }

    /** 缓存项：上下文 + 写入时刻 */
    private record CachedContext(WindowContext context, long cachedAt) {
    }

    private final Map<String, CachedContext> contextCache = new ConcurrentHashMap<>();

    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final DiscoveryClient discoveryClient;

    private final RestTemplate restTemplate;

    public StayLoadContextClient(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(3000);
        this.restTemplate = new RestTemplate(requestFactory);
        // T-SEC-04：work 入站启用 Same-Token 校验，出站必须带凭证；tenantId 头供多租户 SQL 对齐
        this.restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());
            Long tenantId = TenantContextHolder.getTenantId();
            if (tenantId == null) {
                tenantId = com.itxinfei.logistics.common.context.TenantResolver.getTenantId();
            }
            if (tenantId != null && tenantId > 0) {
                request.getHeaders().set(AsyncRequestHeaders.TENANT_ID, String.valueOf(tenantId));
            }
            return execution.execute(request, body);
        });
    }

    /**
     * 取一段停留的装卸货上下文（30 分钟内命中缓存）。
     *
     * @param tenantId  租户ID（<=0 视为缺失，直接返回 null，不落请求）
     * @param truckId   车辆ID
     * @param start     停留起点
     * @param end       停留终点
     * @param centerLng 停留中心经度（可空，空则 nearStation 恒 false）
     * @param centerLat 停留中心纬度
     * @return 上下文；work 不可用/参数不全/解析失败均返回 null（调用方退回无上下文判定，不影响轨迹落库）
     */
    public WindowContext fetchWindowContext(long tenantId, long truckId,
                                            LocalDateTime start, LocalDateTime end,
                                            Double centerLng, Double centerLat) {
        if (tenantId <= 0 || start == null || end == null) {
            return null;
        }
        String cacheKey = truckId + ":" + start;
        long now = System.currentTimeMillis();
        CachedContext cached = contextCache.get(cacheKey);
        if (cached != null && now - cached.cachedAt() < CONTEXT_CACHE_TTL_MS) {
            return cached.context();
        }
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return null;
        }
        try {
            JSONObject window = new JSONObject();
            window.put("start", PARAM_TIME_FORMAT.format(start));
            window.put("end", PARAM_TIME_FORMAT.format(end));
            window.put("centerLng", centerLng);
            window.put("centerLat", centerLat);
            JSONObject body = new JSONObject();
            body.put("tenantId", tenantId);
            body.put("truckId", truckId);
            body.put("windows", List.of(window));

            String url = baseUrl + "/internal/stay/load-context";
            String response = restTemplate.exchange(url, HttpMethod.POST,
                    new HttpEntity<>(body.toJSONString(), jsonHeaders()),
                    String.class).getBody();
            WindowContext context = parse(response);
            if (context == null) {
                return null;
            }
            if (contextCache.size() >= CONTEXT_CACHE_MAX) {
                contextCache.clear();
            }
            contextCache.put(cacheKey, new CachedContext(context, now));
            return context;
        } catch (Exception e) {
            log.warn("[停留上下文] 查询失败（已降级，不影响轨迹落库）: truckId={}, err={}",
                    truckId, e.getMessage());
            return null;
        }
    }

    private static HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    /** 解析响应：data[0].{nearStation,candidates[]}；结构异常返回 null */
    private WindowContext parse(String response) {
        JSONObject json = JSON.parseObject(response);
        Integer code = json == null ? null : json.getInteger("code");
        if (code == null || code != 0) {
            log.warn("[停留上下文] work 拒绝: body={}", response);
            return null;
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            return new WindowContext(Collections.emptyList(), false);
        }
        JSONObject first = data.getJSONObject(0);
        if (first == null) {
            return new WindowContext(Collections.emptyList(), false);
        }
        boolean nearStation = Boolean.TRUE.equals(first.getBoolean("nearStation"));
        JSONArray candidates = first.getJSONArray("candidates");
        List<StayLoadCandidate> list = new ArrayList<>();
        if (candidates != null) {
            for (int i = 0; i < candidates.size(); i++) {
                JSONObject item = candidates.getJSONObject(i);
                if (item == null) {
                    continue;
                }
                list.add(new StayLoadCandidate(item.getString("phase"), item.getLong("taskId"),
                        item.getDouble("lng") == null ? Double.NaN : item.getDouble("lng"),
                        item.getDouble("lat") == null ? Double.NaN : item.getDouble("lat"),
                        item.getString("orderNo")));
            }
        }
        return new WindowContext(list, nearStation);
    }

    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                log.debug("[停留上下文] Nacos 中无可用的 {} 实例（按降级处理）", SERVICE_NAME);
                return null;
            }
            int index = Math.abs(roundRobinIndex.getAndIncrement()) % instances.size();
            ServiceInstance instance = instances.get(index);
            return "http://" + instance.getHost() + ":" + instance.getPort();
        } catch (Exception e) {
            log.warn("[停留上下文] 从 Nacos 获取 {} 实例失败", SERVICE_NAME, e);
            return null;
        }
    }
}
