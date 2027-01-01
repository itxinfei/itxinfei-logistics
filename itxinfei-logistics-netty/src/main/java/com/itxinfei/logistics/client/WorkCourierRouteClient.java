package com.itxinfei.logistics.client;

import cn.dev33.satoken.same.SaSameUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * itxinfei-logistics-work 末端路线客户端（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>用途：netty 判定快递员是否偏离计划路线时，按 courierId 拉取「当前剩余停靠点」
 * （顺序 + 网点坐标），作为计划走廊。数据源是 work 的内部端点
 * {@code GET /pickup-dispatch-task/internal/courier-route}。</p>
 *
 * <p>为什么不引 Feign：与 {@link TruckBaseClient}/{@link WorkTaskTransportClient} 同口径——
 * netty 的 pom 只依赖 common，用 Nacos {@link DiscoveryClient} + JDK {@link RestTemplate} 直连。</p>
 *
 * <p>缓存 60 秒：设备秒级上报，逐点跨服务拉路线会把 work 打满；路线在一次重排周期内
 * 不会变（重排由本链路自己触发），60 秒延迟完全够用。失败一律返回空列表（fail-open）：
 * 判不了走廊就跳过偏离检测，绝不影响轨迹落库。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class WorkCourierRouteClient {

    /** itxinfei-logistics-work 在 Nacos 的服务名 */
    private static final String SERVICE_NAME = "itxinfei-logistics-work";

    /** 路线快照缓存 TTL（毫秒） */
    private static final long ROUTE_CACHE_TTL_MS = 60 * 1000L;

    /** 缓存容量上限：超出整体清空，避免无界增长 */
    private static final int ROUTE_CACHE_MAX = 5000;

    /**
     * 计划走廊上的一个停靠点（只保留判定需要的字段）
     *
     * @param taskId 取派件任务id
     * @param seq    当前顺序号（null=未排线）
     * @param lng    网点经度（口径随 sys_org，百度 BD09）
     * @param lat    网点纬度（口径随 sys_org，百度 BD09）
     */
    public record RoutePoint(Long taskId, Integer seq, String lng, String lat) {
    }

    private record CachedRoute(List<RoutePoint> points, long cachedAt) {
    }

    private final ConcurrentHashMap<Long, CachedRoute> routeCache = new ConcurrentHashMap<>();

    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final DiscoveryClient discoveryClient;

    private final RestTemplate restTemplate;

    public WorkCourierRouteClient(DiscoveryClient discoveryClient) {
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
     * 取某快递员的剩余末端停靠点（60 秒内命中缓存）。
     *
     * @param courierId 快递员id（sys_user.id）
     * @return 停靠点列表（按 work 返回顺序，即 route_seq 升序）；不可用/无数据返回空列表
     */
    public List<RoutePoint> fetchRoutePoints(Long courierId) {
        if (courierId == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        CachedRoute cached = routeCache.get(courierId);
        if (cached != null && now - cached.cachedAt() < ROUTE_CACHE_TTL_MS) {
            return cached.points();
        }
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return List.of();
        }
        String url = baseUrl + "/pickup-dispatch-task/internal/courier-route?courierId={courierId}";
        try {
            String body = restTemplate.getForObject(url, String.class, courierId);
            List<RoutePoint> points = parse(body);
            if (routeCache.size() >= ROUTE_CACHE_MAX) {
                routeCache.clear();
            }
            routeCache.put(courierId, new CachedRoute(points, now));
            return points;
        } catch (Exception e) {
            log.warn("[末端偏离] 查询快递员[{}]计划路线失败（已降级，跳过本次偏离判定）", courierId, e);
            return List.of();
        }
    }

    /**
     * 解析 work 返回：内部端点直接返回数组，若被全局包装成 {@code {data:[...]}} 也兼容。
     * 任何解析异常都返回空列表（调用方跳过判定）。
     */
    private List<RoutePoint> parse(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JSONArray array;
        String trimmed = body.trim();
        if (trimmed.startsWith("[")) {
            array = JSON.parseArray(trimmed);
        } else {
            JSONObject json = JSON.parseObject(trimmed);
            JSONArray data = json == null ? null : json.getJSONArray("data");
            if (data == null) {
                return List.of();
            }
            array = data;
        }
        List<RoutePoint> points = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JSONObject item = array.getJSONObject(i);
            if (item == null) {
                continue;
            }
            points.add(new RoutePoint(
                    item.getLong("taskId"),
                    item.getInteger("seq"),
                    item.getString("lng"),
                    item.getString("lat")));
        }
        return points;
    }

    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                log.debug("[末端偏离] Nacos 中无可用的 {} 实例（按降级处理）", SERVICE_NAME);
                return null;
            }
            int index = Math.abs(roundRobinIndex.getAndIncrement()) % instances.size();
            ServiceInstance instance = instances.get(index);
            return "http://" + instance.getHost() + ":" + instance.getPort();
        } catch (Exception e) {
            log.warn("[末端偏离] 从 Nacos 获取 {} 实例失败", SERVICE_NAME, e);
            return null;
        }
    }
}
