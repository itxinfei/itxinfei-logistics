package com.itxinfei.logistics.client;

import cn.dev33.satoken.same.SaSameUtil;
import com.alibaba.fastjson2.JSON;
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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * itxinfei-logistics-base 车辆心跳客户端
 *
 * <p>背景：itxinfei-logistics-netty 的 pom 未引入 itxinfei-logistics-service-api（base 域契约） 与 spring-cloud-starter-openfeign，
 * 且本次改造禁止改 pom。因此不使用 {@code TruckFeign}，改为通过 Nacos 服务发现
 * （{@link DiscoveryClient}）拿到 itxinfei-logistics-base 实例后，用 JDK 自带的
 * {@link RestTemplate}（SimpleClientHttpRequestFactory 基于 HttpURLConnection，
 * 无新增第三方依赖）直接发起 HTTP 调用。</p>
 *
 * <p>语义约定：上报参数 businessId 即车辆主键 id；HTTP 查询参数名保留为
 * {@code deviceGpsId} 以与 itxinfei-logistics-base {@code TruckController} 的线上接口保持兼容。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-10-07
 */
@Slf4j
@Component
public class TruckBaseClient {

    /**
     * itxinfei-logistics-base 在 Nacos 的服务名（itxinfei-logistics-base bootstrap.yml: spring.application.name=itxinfei-logistics-base）
     */
    private static final String SERVICE_NAME = "itxinfei-logistics-base";

    /**
     * 时间统一按 ISO 本地时间传输（itxinfei-logistics-base 端用 @DateTimeFormat(iso=DATE_TIME) 接收）
     */
    private static final DateTimeFormatter ISO_TIME_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /**
     * 轮询下标（多实例时简单轮询）
     */
    private final AtomicInteger roundRobinIndex = new AtomicInteger(0);

    private final DiscoveryClient discoveryClient;

    /**
     * RestTemplate：JDK HttpURLConnection 实现，设置短超时防止拖死消费/调度线程
     */
    private final RestTemplate restTemplate;

    public TruckBaseClient(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(3000);
        requestFactory.setReadTimeout(5000);
        this.restTemplate = new RestTemplate(requestFactory);
        // T-SEC-04：itxinfei-logistics-base 入站已启用 Same-Token 校验，出站调用必须注入凭证，否则心跳/查证请求被 401 拒绝
        //（姿势对齐网关 ForwardSameTokenFilter：头名 SaSameUtil.SAME_TOKEN，值 getToken()，Redis 共享变量多实例一致）
        this.restTemplate.getInterceptors().add((request, body, execution) -> {
            request.getHeaders().set(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());
            // 多租户：itxinfei-logistics-base 的心跳/查证 SQL 由多租户插件追加 tenant_id 条件，缺失该头时下游回落租户 0，
            // 车辆（tenant_id=1）会更新 0 行并返回「车辆不存在或已禁用」，心跳恒失败。
            // 取值来源：系统态（MQ 消费线程）用 ThreadLocal；HTTP 请求线程网关注入了租户头，
            // ThreadLocal 为空时回落 TenantResolver，否则下游按租户 0 处理会更新 0 行。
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
     * 上报心跳：将对应车辆置为在线并刷新心跳时间
     *
     * @param truckId       车辆主键 id（上报消息中的 businessId）
     * @param heartbeatTime 心跳时间（由 itxinfei-logistics-netty 服务端生成，防止设备时钟造假）
     * @return true-itxinfei-logistics-base 更新成功；false-itxinfei-logistics-base 不可用或车辆不存在/已禁用
     */
    public boolean updateHeartbeat(String truckId, LocalDateTime heartbeatTime) {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            return false;
        }
        String url = baseUrl + "/base/truck/heartbeat?deviceGpsId={truckId}&heartbeatTime={heartbeatTime}";
        try {
            String body = restTemplate.exchange(url, HttpMethod.PUT, null, String.class,
                    truckId, heartbeatTime.format(ISO_TIME_FORMATTER)).getBody();
            return isResultSuccess(body);
        } catch (Exception e) {
            log.warn("[GPS心跳] 调用 itxinfei-logistics-base 心跳接口失败: truckId={}", truckId, e);
            return false;
        }
    }

    /**
     * 查证车辆是否存在（A18 最小集/R2-3 轨迹防伪造：TCP 报文 businessId 必须是真实卡车）
     *
     * <p>调 itxinfei-logistics-base {@code GET /base/truck/{id}}（不存在时返回空响应体）。</p>
     *
     * @param truckId 车辆主键 id
     * @return true-存在；false-不存在；null-itxinfei-logistics-base 不可用或调用异常（调用方按 fail-open 放行，防抖动打断正常上报）
     */
    public Boolean truckExists(String truckId) {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            return null;
        }
        String url = baseUrl + "/base/truck/{id}";
        try {
            String body = restTemplate.getForObject(url, String.class, truckId);
            return body != null && !body.isEmpty();
        } catch (Exception e) {
            log.warn("[GPS防伪造] 查证车辆存在性失败（按 fail-open 处理）: truckId={}", truckId, e);
            return null;
        }
    }

    /**
     * 查车辆车牌（告警中心展示富化：列表只有 truckId，用户认不出是哪辆车）。
     *
     * <p>复用 {@code GET /base/truck/{id}}（TruckController.findById → TruckDto 含 licensePlate），
     * 与 truckExists 同一端点，只多解析一次 JSON。查询失败返回 null，
     * 调用方回落显示原始 truckId（fail-open 口径与 truckExists 一致：展示层富化不该阻断主流程）。</p>
     *
     * @param truckId 车辆主键 id
     * @return 车牌号；车辆不存在 / itxinfei-logistics-base 不可用 / 解析失败均返回 null
     */
    public String truckPlate(String truckId) {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null || truckId == null || truckId.isBlank()) {
            return null;
        }
        String url = baseUrl + "/base/truck/{id}";
        try {
            org.springframework.http.ResponseEntity<String> resp = restTemplate.exchange(url, org.springframework.http.HttpMethod.GET, null, String.class, truckId);
            String body = resp.getBody();
            if (body == null || body.isEmpty()) {
                return null;
            }
            JSONObject json = JSON.parseObject(body);
            // TruckController.findById 直接返回扁平 TruckDto（不包 Result 外壳）；
            // 兼容 {code,msg,data} 包装结构，取 data 优先，扁平结构回落顶层 licensePlate
            JSONObject dto = null;
            Object data = json == null ? null : json.get("data");
            if (data instanceof JSONObject) {
                dto = (JSONObject) data;
            } else if (data != null) {
                dto = JSON.parseObject(String.valueOf(data));
            } else if (json != null) {
                dto = json;
            }
            if (dto == null) {
                return null;
            }
            String plate = dto.getString("licensePlate");
            return plate == null || plate.isBlank() ? null : plate;
        } catch (Exception e) {
            log.warn("[告警富化] 查车牌失败（回落显示 truckId）: truckId={}", truckId, e);
            return null;
        }
    }

    /**
     * 通知 itxinfei-logistics-base 将心跳超时车辆置为离线
     *
     * @param threshold 离线阈值（last_heartbeat_time 早于该值的在线车辆置离线）
     * @return 受影响行数；-1 表示调用失败（调用方按降级处理）
     */
    public int markOffline(LocalDateTime threshold) {
        String baseUrl = resolveBaseUrl();
        if (baseUrl == null) {
            return -1;
        }
        String url = baseUrl + "/base/truck/heartbeat/mark-offline?threshold={threshold}";
        try {
            String body = restTemplate.exchange(url, HttpMethod.PUT, null, String.class,
                    threshold.format(ISO_TIME_FORMATTER)).getBody();
            if (!isResultSuccess(body)) {
                return -1;
            }
            JSONObject jsonObject = JSON.parseObject(body);
            Integer affected = jsonObject.getInteger("data");
            return affected == null ? 0 : affected;
        } catch (Exception e) {
            log.warn("[GPS心跳扫描] 调用 itxinfei-logistics-base 置离线接口失败", e);
            return -1;
        }
    }

    /**
     * 单体形态下 base 服务的内部路径前缀（由单体 application.yml 注入，
     * 形如 {@code /__svc/itxinfei-logistics-base}）；微服务形态留空，直连 base 实例裸路径。
     *
     * <p>背景：单体用 PrefixRequestMappingHandlerMapping 给各模块 Controller 统一加
     * /__svc/&lt;服务名&gt; 前缀，Feign 回环由 FeignLoopbackConfig 自动补此前缀；本类是手写
     * RestTemplate 不走 Feign，必须自行补前缀，否则单体下回环裸 /base/** 恒 404
     * （GPS 心跳扫描 mark-offline 实测）。</p>
     */
    @org.springframework.beans.factory.annotation.Value("${itxinfei-logistics.loopback.base-service-prefix:}")
    private String baseServicePrefix;

    /**
     * 解析最终调用根地址：服务发现实例根地址 + 单体内部前缀（微服务下前缀为空，行为不变）。
     */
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

    /**
     * 从 Nacos 选择一个 itxinfei-logistics-base 实例（轮询），返回根地址
     *
     * @return 形如 http://192.168.20.88:8185；无可用实例返回 null
     */
    private String chooseInstanceUrl() {
        try {
            List<ServiceInstance> instances = discoveryClient.getInstances(SERVICE_NAME);
            if (instances == null || instances.isEmpty()) {
                log.debug("[GPS心跳] Nacos 中无可用的 {} 实例（按降级处理）", SERVICE_NAME);
                return null;
            }
            int index = Math.abs(roundRobinIndex.getAndIncrement()) % instances.size();
            ServiceInstance instance = instances.get(index);
            return "http://" + instance.getHost() + ":" + instance.getPort();
        } catch (Exception e) {
            log.warn("[GPS心跳] 从 Nacos 获取 {} 实例失败", SERVICE_NAME, e);
            return null;
        }
    }

    /**
     * 解析 itxinfei-logistics-base 统一返回结构，code=0 为成功
     *
     * @param body 响应体
     * @return true-成功
     */
    private boolean isResultSuccess(String body) {
        if (body == null || body.isEmpty()) {
            return false;
        }
        try {
            JSONObject jsonObject = JSON.parseObject(body);
            Integer code = jsonObject.getInteger("code");
            return code != null && code == 0;
        } catch (Exception e) {
            log.warn("[GPS心跳] itxinfei-logistics-base 返回内容解析失败: body={}", body);
            return false;
        }
    }
}
