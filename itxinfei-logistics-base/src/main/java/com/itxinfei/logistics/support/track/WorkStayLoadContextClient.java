package com.itxinfei.logistics.support.track;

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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * itxinfei-logistics-work 停留装卸货上下文客户端（《93》§SPEC-3.6 / M7 第二批，夜间回填专用）。
 *
 * <p>供 {@code StayPointArchiverTask} 一次把一辆车全天的停留窗口批量发给 work，
 * 拿回装/卸相位候选与网点覆盖标记，使离线回填与在线识别走同一套判定口径。</p>
 *
 * <p><b>为什么不引 Feign</b>：与 netty 的 {@code StayLoadContextClient} 保持同一口径
 * （Nacos {@link DiscoveryClient} 取实例 + JDK {@link RestTemplate}），零新增第三方依赖。</p>
 *
 * <p><b>失败一律整体降级</b>：work/auth 不可用时返回 null，由 Job 退回「无上下文」判定，
 * 绝不让回填任务因为跨域数据查不到而中断（跨域数据只是增强项）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class WorkStayLoadContextClient {

    /** itxinfei-logistics-work 在 Nacos 的服务名 */
    private static final String SERVICE_NAME = "itxinfei-logistics-work";

    /** 与 work 侧 {@code StayLoadContextServiceImpl.MAX_WINDOWS} 对齐的单批上限 */
    private static final int MAX_WINDOWS_PER_BATCH = 200;

    /** 出站时间格式：与 work {@code IStayLoadContextService#parseWindowTime} 同一口径 */
    private static final DateTimeFormatter PARAM_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 一个窗口的上下文（候选 + 是否落网点覆盖） */
    public record WindowContext(List<StayLoadCandidate> candidates, boolean nearStation) {
    }

    /** 待查询窗口（坐标即停留中心） */
    public record WindowQuery(LocalDateTime start, LocalDateTime end,
                              double centerLng, double centerLat) {
    }

    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final DiscoveryClient discoveryClient;

    private final RestTemplate restTemplate;

    public WorkStayLoadContextClient(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(5000);
        this.restTemplate = new RestTemplate(requestFactory);
        // T-SEC-04：work 入站启用 Same-Token 校验，出站必须带凭证
        this.restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());
            Long tenantId = TenantContextHolder.getTenantId();
            if (tenantId != null && tenantId > 0) {
                request.getHeaders().set(AsyncRequestHeaders.TENANT_ID, String.valueOf(tenantId));
            }
            return execution.execute(request, body);
        });
    }

    /**
     * 批量取窗口上下文（自动按 200 个一批分片，结果顺序与入参一致）。
     *
     * @return 与 windows 等长同序的结果；入参为空返回空列表；work 不可用/被拒/解析失败返回 null
     */
    public List<WindowContext> fetch(long tenantId, long truckId, List<WindowQuery> windows) {
        if (windows == null || windows.isEmpty()) {
            return Collections.emptyList();
        }
        String baseUrl = chooseInstanceUrl();
        if (baseUrl == null) {
            return null;
        }
        List<WindowContext> results = new ArrayList<>(windows.size());
        for (int from = 0; from < windows.size(); from += MAX_WINDOWS_PER_BATCH) {
            List<WindowQuery> batch = windows.subList(from, Math.min(from + MAX_WINDOWS_PER_BATCH, windows.size()));
            List<WindowContext> part = fetchBatch(baseUrl, tenantId, truckId, batch);
            if (part == null) {
                return null;
            }
            results.addAll(part);
        }
        return results;
    }

    private List<WindowContext> fetchBatch(String baseUrl, long tenantId, long truckId,
                                           List<WindowQuery> windows) {
        JSONArray array = new JSONArray();
        for (WindowQuery window : windows) {
            JSONObject item = new JSONObject();
            item.put("start", PARAM_TIME_FORMAT.format(window.start()));
            item.put("end", PARAM_TIME_FORMAT.format(window.end()));
            item.put("centerLng", window.centerLng());
            item.put("centerLat", window.centerLat());
            array.add(item);
        }
        JSONObject body = new JSONObject();
        body.put("tenantId", tenantId);
        body.put("truckId", truckId);
        body.put("windows", array);
        try {
            String url = baseUrl + "/internal/stay/load-context";
            String response = restTemplate.exchange(url, HttpMethod.POST,
                    new HttpEntity<>(body.toJSONString(), jsonHeaders()), String.class).getBody();
            return parse(response);
        } catch (Exception e) {
            log.warn("[停留上下文] 批量查询失败（回填降级为无上下文）: truckId={}, err={}",
                    truckId, e.getMessage());
            return null;
        }
    }

    private static HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    /** 解析响应 data[] → WindowContext 列表；长度不足按位补 null 由调用方判空 */
    private List<WindowContext> parse(String response) {
        JSONObject json = JSON.parseObject(response);
        Integer code = json == null ? null : json.getInteger("code");
        if (code == null || code != 0) {
            log.warn("[停留上下文] work 拒绝: body={}", response);
            return null;
        }
        JSONArray data = json.getJSONArray("data");
        if (data == null || data.isEmpty()) {
            return Collections.emptyList();
        }
        List<WindowContext> contexts = new ArrayList<>(data.size());
        for (int i = 0; i < data.size(); i++) {
            JSONObject item = data.getJSONObject(i);
            if (item == null) {
                contexts.add(new WindowContext(Collections.emptyList(), false));
                continue;
            }
            boolean nearStation = Boolean.TRUE.equals(item.getBoolean("nearStation"));
            JSONArray candidates = item.getJSONArray("candidates");
            List<StayLoadCandidate> list = new ArrayList<>();
            if (candidates != null) {
                for (int j = 0; j < candidates.size(); j++) {
                    JSONObject candidate = candidates.getJSONObject(j);
                    if (candidate == null) {
                        continue;
                    }
                    list.add(new StayLoadCandidate(candidate.getString("phase"), candidate.getLong("taskId"),
                            candidate.getDouble("lng") == null ? Double.NaN : candidate.getDouble("lng"),
                            candidate.getDouble("lat") == null ? Double.NaN : candidate.getDouble("lat"),
                            candidate.getString("orderNo")));
                }
            }
            contexts.add(new WindowContext(list, nearStation));
        }
        return contexts;
    }

    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                log.debug("[停留上下文] Nacos 中无可用的 {} 实例（回填降级）", SERVICE_NAME);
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
