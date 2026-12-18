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
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * itxinfei-logistics-work 运输任务客户端（《79》卡 H-3 / TRK-04 到场打卡）
 *
 * <p>为什么不引 Feign：itxinfei-logistics-netty 的 pom 只依赖 common（不引 service-api 与 openfeign），
 * 与 {@link TruckBaseClient} 保持同一口径——用 Nacos {@link DiscoveryClient} 取实例 + JDK {@link RestTemplate} 直连，
 * 零新增第三方依赖。</p>
 *
 * <p>终点坐标缓存 5 分钟：设备每秒级上报，逐点跨服务查任务坐标会把 work 打满；
 * 任务终点在一次运输中不会变，5 分钟延迟完全够用。</p>
 */
@Slf4j
@Component
public class WorkTaskTransportClient {

    /** itxinfei-logistics-work 在 Nacos 的服务名 */
    private static final String SERVICE_NAME = "itxinfei-logistics-work";

    /** 终点坐标缓存 TTL（毫秒） */
    private static final long TARGET_CACHE_TTL_MS = 5 * 60 * 1000L;

    /** 缓存容量上限：超出整体清空，避免无界增长 */
    private static final int TARGET_CACHE_MAX = 5000;

    /** 到场目标（任务终点坐标 + 已有到达时间） */
    public record ArrivalTarget(BigDecimal deliverLongitude, BigDecimal deliverLatitude,
                                LocalDateTime actualArrivalTime) {

        /** 是否有可用于半径判定的终点坐标 */
        public boolean hasCoordinate() {
            return deliverLongitude != null && deliverLatitude != null;
        }

        /** 是否已打过卡（人工到达确认也算） */
        public boolean alreadyArrived() {
            return actualArrivalTime != null;
        }
    }

    /** 缓存项：目标 + 写入时刻 */
    private record CachedTarget(ArrivalTarget target, long cachedAt) {
    }

    private final Map<Long, CachedTarget> targetCache = new ConcurrentHashMap<>();

    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final DiscoveryClient discoveryClient;

    private final RestTemplate restTemplate;

    public WorkTaskTransportClient(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(3000);
        this.restTemplate = new RestTemplate(requestFactory);
        // T-SEC-04：work 入站启用 Same-Token 校验，出站必须带凭证；tenantId 头供多租户 SQL 对齐
        this.restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());
            // 系统态（MQ 消费线程）用 ThreadLocal；HTTP 请求线程网关注入了租户头，ThreadLocal 为空，
            // 必须回落 TenantResolver，否则 /internal 端点拿不到租户、SQL tenant_id=null 恒查空（C4 Step 3）。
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
     * 取任务到场目标（5 分钟内命中缓存）。
     *
     * @param taskId 运输任务ID
     * @return 目标信息；work 不可用/任务不存在/解析失败均返回 null（调用方跳过判定，不影响轨迹落库）
     */
    public ArrivalTarget fetchArrivalTarget(Long taskId) {
        if (taskId == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        CachedTarget cached = targetCache.get(taskId);
        if (cached != null && now - cached.cachedAt() < TARGET_CACHE_TTL_MS) {
            return cached.target();
        }
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return null;
        }
        String url = baseUrl + "/transport-task/{id}/internal/arrival-target";
        try {
            String body = restTemplate.getForObject(url, String.class, taskId);
            JSONObject json = JSON.parseObject(body);
            JSONObject data = json == null ? null : json.getJSONObject("data");
            if (data == null) {
                // code!=0（任务不存在等）不缓存：任务可能是尚未同步到 work 的新任务
                return null;
            }
            ArrivalTarget target = new ArrivalTarget(
                    data.getBigDecimal("deliverLongitude"),
                    data.getBigDecimal("deliverLatitude"),
                    data.getObject("actualArrivalTime", LocalDateTime.class));
            if (targetCache.size() >= TARGET_CACHE_MAX) {
                targetCache.clear();
            }
            targetCache.put(taskId, new CachedTarget(target, now));
            return target;
        } catch (Exception e) {
            log.warn("[GPS到场] 查询运输任务[{}]终点坐标失败（已降级，不影响轨迹落库）", taskId, e);
            return null;
        }
    }

    /**
     * 通知 work 给任务打上"GPS 到场"时间戳（幂等，已有到达时间返回 false）。
     *
     * @param taskId 运输任务ID
     * @return true=本次写入成功
     */
    public boolean markArrive(Long taskId) {
        if (taskId == null) {
            return false;
        }
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return false;
        }
        String url = baseUrl + "/transport-task/{id}/internal/arrive";
        try {
            String body = restTemplate.exchange(url, HttpMethod.POST, null, String.class, taskId).getBody();
            JSONObject json = JSON.parseObject(body);
            Integer code = json == null ? null : json.getInteger("code");
            if (code == null || code != 0) {
                log.warn("[GPS到场] 运输任务[{}]自动打卡被拒: body={}", taskId, body);
                return false;
            }
            boolean stamped = Boolean.TRUE.equals(json.getBoolean("data"));
            if (stamped) {
                // 打卡成功后让缓存失效：下一轮重新取目标时能读到 actualArrivalTime，避免重复 POST
                targetCache.remove(taskId);
            }
            return stamped;
        } catch (Exception e) {
            log.warn("[GPS到场] 运输任务[{}]自动打卡调用失败（已降级）", taskId, e);
            return false;
        }
    }

    /**
     * 取某司机（登录用户）名下作业单对应的车辆ID集合（C4 Step 2.1 轨迹归属，只读）。
     *
     * <p>失败一律返回空列表：调用方按「判不了归属」处理（从严拒绝），不因为 work 抖动放行。</p>
     *
     * @param userId 当前登录用户ID
     * @return truck_id 列表；userId 为空/work 不可用/解析失败均返回空列表
     */
    public List<Long> fetchDriverTruckIds(Long userId) {
        if (userId == null) {
            return java.util.Collections.emptyList();
        }
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return java.util.Collections.emptyList();
        }
        String url = baseUrl + "/transport-task/internal/driver-truck-ids?userId={userId}";
        try {
            String body = restTemplate.getForObject(url, String.class, userId);
            JSONObject json = JSON.parseObject(body);
            Integer code = json == null ? null : json.getInteger("code");
            if (code == null || code != 0) {
                log.warn("[轨迹归属] work 拒绝查询司机[{}]车辆: body={}", userId, body);
                return java.util.Collections.emptyList();
            }
            JSONArray data = json.getJSONArray("data");
            if (data == null || data.isEmpty()) {
                return java.util.Collections.emptyList();
            }
            return data.toJavaList(Long.class);
        } catch (Exception e) {
            log.warn("[轨迹归属] 查询司机[{}]车辆失败（按拒绝处理）", userId, e);
            return java.util.Collections.emptyList();
        }
    }

    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                log.debug("[GPS到场] Nacos 中无可用的 {} 实例（按降级处理）", SERVICE_NAME);
                return null;
            }
            int index = Math.abs(roundRobinIndex.getAndIncrement()) % instances.size();
            ServiceInstance instance = instances.get(index);
            return "http://" + instance.getHost() + ":" + instance.getPort();
        } catch (Exception e) {
            log.warn("[GPS到场] 从 Nacos 获取 {} 实例失败", SERVICE_NAME, e);
            return null;
        }
    }
}
