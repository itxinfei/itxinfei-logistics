package com.itxinfei.logistics.client;

import cn.dev33.satoken.same.SaSameUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * itxinfei-logistics-base 电子围栏客户端（M5 进出围栏判定取数）。
 *
 * <p>背景同 {@link TruckBaseClient}：netty 的 pom 未引入 service-api / openfeign，跨服务只能走
 * 服务发现 + JDK {@link RestTemplate}，并注入 Same-Token 与租户头，否则 base 入站校验直接 401。</p>
 *
 * <p>取数策略：<b>本地全量缓存 + 60 秒惰性刷新</b>。围栏量级小（dev 实测机构 21 / 快递员 8），
 * 判定又是逐轨迹点进行，每帧发 HTTP 会放大延迟且把 base 拖进 GPS 主链——故只在缓存过期时拉一次，
 * 拉取失败保留旧缓存（宁可短时用旧围栏，也不让判定链路整体失效）。</p>
 *
 * <p>合并机构（base_org_scope）与快递员（base_courier_scope）两类围栏：两者主键各自生成，
 * 单看数字 id 有理论撞号可能，因此对外暴露的 {@link FenceView#key()} 带来源前缀做状态键，
 * {@code id} 原样透出供告警落库。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Slf4j
@Component
public class ScopeBaseClient {

    private static final String SERVICE_NAME = "itxinfei-logistics-base";

    /** 缓存刷新周期（毫秒）：围栏变更低频，60s 足够 */
    private static final long REFRESH_INTERVAL_MS = 60_000L;

    /**
     * 轮询下标（多实例简单轮询）
     */
    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final DiscoveryClient discoveryClient;

    private final RestTemplate restTemplate;

    /** 当前缓存快照：整体替换，读方按引用变化判断是否需要重建解析结果 */
    private volatile List<FenceView> fences = List.of();

    /** 上次成功刷新的时间戳；0 表示从未加载 */
    private volatile long lastLoadedAt;

    @Value("${itxinfei-logistics.loopback.base-service-prefix:}")
    private String baseServicePrefix;

    public ScopeBaseClient(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        // 与 TruckBaseClient 同口径：连接 3s / 读取 5s，绝不拖死 MQ 消费线程
        requestFactory.setConnectTimeout(3000);
        requestFactory.setReadTimeout(5000);
        this.restTemplate = new RestTemplate(requestFactory);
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
     * 取全量围栏（缓存视图）；到期自动刷新，刷新失败沿用旧缓存。
     *
     * @return 不可变快照，永不为 null
     */
    public List<FenceView> getFences() {
        long now = System.currentTimeMillis();
        if (now - lastLoadedAt >= REFRESH_INTERVAL_MS) {
            refresh();
        }
        return fences;
    }

    /** 主动清空缓存（配置热更新/测试用），下次读取会重新拉取 */
    public void invalidate() {
        lastLoadedAt = 0L;
    }

    private synchronized void refresh() {
        // 双检：并发读取可能同时进来，避免重复拉取
        if (System.currentTimeMillis() - lastLoadedAt < REFRESH_INTERVAL_MS) {
            return;
        }
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            log.warn("[围栏取数] Nacos 无可用 {} 实例，沿用旧缓存", SERVICE_NAME);
            return;
        }
        try {
            List<FenceView> merged = new ArrayList<>();
            merged.addAll(fetchFences(baseUrl + "/scope/agency/bounds", "org"));
            merged.addAll(fetchFences(baseUrl + "/scope/courier/bounds", "courier"));
            this.fences = List.copyOf(merged);
            this.lastLoadedAt = System.currentTimeMillis();
            log.info("[围栏取数] 刷新完成：机构/快递员围栏合计 {} 条", fences.size());
        } catch (Exception e) {
            // 任何异常都只记不抛：围栏是增强能力，不能反过来打断 GPS 主消费链路
            log.warn("[围栏取数] 刷新失败，沿用旧缓存（旧缓存条数={}）", fences.size(), e);
        }
    }

    /**
     * 拉某一类围栏列表。base 端返回裸数组（非 Result 包装），元素形如
     * {@code {"id":"123","agencyId":"...","areaId":"...","mutiPoints":[[{"lng":..,"lat":..}]]}}。
     */
    private List<FenceView> fetchFences(String url, String source) {
        String body = restTemplate.getForObject(url, String.class);
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JSONArray array = JSON.parseArray(body);
        List<FenceView> views = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JSONObject item = array.getJSONObject(i);
            if (item == null) {
                continue;
            }
            views.add(new FenceView(
                    item.getString("id"),
                    source,
                    item.getJSONArray("mutiPoints")));
        }
        return views;
    }

    private String resolveBaseUrl() {
        String root = chooseInstanceUrl();
        if (root == null) {
            return null;
        }
        String prefix = baseServicePrefix == null ? "" : baseServicePrefix.trim();
        while (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        return root + prefix;
    }

    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                return null;
            }
            int index = Math.abs(roundRobinIndex.getAndIncrement()) % instances.size();
            ServiceInstance instance = instances.get(index);
            return "http://" + instance.getHost() + ":" + instance.getPort();
        } catch (Exception e) {
            log.warn("[围栏取数] 从 Nacos 获取 {} 实例失败", SERVICE_NAME, e);
            return null;
        }
    }

    /**
     * 围栏视图（一次判定用的最小数据）。
     *
     * @param id            原始主键字符串（雪花，超出 JS 安全整数，故用字符串承载）
     * @param source        来源：{@code org}=机构范围，{@code courier}=快递员范围
     * @param mutiPoints    顶点环集合（直接来自 base DTO，保持 JSON 结构）
     */
    public record FenceView(String id, String source, JSONArray mutiPoints) {

        /** 状态键：带来源前缀，规避两张表主键理论撞号 */
        public String key() {
            return source + ":" + id;
        }

        /** 落库用围栏id（原始主键） */
        public Long fenceId() {
            try {
                return id == null ? null : Long.parseLong(id);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        public boolean hasPoints() {
            return mutiPoints != null && !mutiPoints.isEmpty();
        }
    }
}
