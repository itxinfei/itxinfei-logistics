package com.itxinfei.logistics.common.geo;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 百度地图地理服务实现（批3 收敛：原 {@code BaiduMapUtils} 与 {@code EntCoordSyncJob}
 * 两套 HTTP 调用合并至此，全仓百度 Web 服务外呼唯一出口）。
 *
 * <p><b>AK 链路</b>：静态读取器由 {@code BaiduAkBridge} 注入「参数库 sys_config →
 * Environment(-D/环境变量)」（BFF 侧覆盖为 ConfigFeign 链），与原静态工具同链；
 * 未装配时回落 JVM {@code -Dbaidu.map.ak}。</p>
 *
 * <p><b>坐标序</b>：接口契约 {@code lng,lat}；百度 Web 服务 URL 入参为 {@code lat,lng}，
 * 仅在 {@link #toBaiduOrder} 拼 URL 边界交换一次。</p>
 *
 * <p><b>行为保持（等价变换）</b>：连接/读取超时 1000/2000ms、30 分钟本地缓存、
 * {@code status!=0} 时 evict AK 并返回 null（后台改 Key 不重启生效）、日志 maskAk 脱敏。</p>
 */
@Slf4j
@Component("baiduGeoClient")
public class BaiduGeoClient implements GeoClient {

    /** 参数配置表中的百度地图服务端 AK 键名（与 BaiduAkBridge 同键） */
    public static final String CONFIG_KEY_BAIDU_AK = "baidu.map.ak";

    /**
     * AK 动态读取器（Spring 装配入口，业务代码勿调）。
     * 每次调用现取，后台改库后最长一个缓存 TTL 即生效。
     */
    private static volatile Supplier<String> akReader;

    /** 百度返回失败（status!=0）时的 AK 缓存清除动作（服务侧=DynamicConfigService.evict，BFF 侧=no-op） */
    private static volatile Consumer<String> akEvict = key -> { };

    /** Spring 装配入口（由 BaiduAkBridge 调用，业务代码勿调） */
    public static void setAkReader(Supplier<String> reader, Consumer<String> evict) {
        akReader = reader;
        akEvict = evict != null ? evict : key -> { };
    }

    /** 取当前生效的 AK：动态链路 → -D；为空表示尚未配置 */
    static String currentAk() {
        Supplier<String> reader = akReader;
        return reader != null ? reader.get() : System.getProperty(CONFIG_KEY_BAIDU_AK, "");
    }

    // 连接/读取超时（毫秒），避免外部服务抖动时请求线程被无限阻塞（原两套实现同值）
    private static final int CONNECT_TIMEOUT = 1000;
    private static final int READ_TIMEOUT = 2000;

    // 本地业务缓存：降低百度API调用频次（TTL 30分钟，零依赖，原 BaiduMapUtils 同值）
    private static final long CACHE_TTL_MS = 30 * 60 * 1000L;
    private final ConcurrentHashMap<String, CacheValue<String>> coordCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CacheValue<Double>> distanceCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CacheValue<Map<String, Object>>> reverseCache = new ConcurrentHashMap<>();

    private static final class CacheValue<T> {
        final T value;
        final long expireAt;
        CacheValue(T value) {
            this.value = value;
            this.expireAt = System.currentTimeMillis() + CACHE_TTL_MS;
        }
        boolean alive() {
            return System.currentTimeMillis() < expireAt;
        }
    }

    /**
     * 地理编码（地址 → "lng,lat"，WGS84）。
     * 地址预处理沿原 EntCoordSyncJob 语义（去全部空白、「#」→「栋」）。
     * 百度原生返回 BD09（显式 ret_coordtype=bd09ll 声明），内部转 WGS84 作为契约坐标
     * （2026-10-17 拍板修复：此前 BD09 结果被当 WGS84 喂逆地理/区域校验，存在百米级偏差）。
     */
    @Override
    public String geocode(String address) {
        if (address == null || address.trim().isEmpty()) {
            return null;
        }
        address = address.replaceAll("\\s*", "").replace("#", "栋");
        CacheValue<String> cached = coordCache.get(address);
        if (cached != null && cached.alive()) {
            return cached.value;
        }
        String coord = doGeocode(address);
        if (coord != null) {
            coordCache.put(address, new CacheValue<>(coord));
        }
        return coord;
    }

    private String doGeocode(String address) {
        String ak = currentAk();
        if (ak == null || ak.isEmpty()) {
            log.warn("未配置百度地图AK（参数键 {}），地理编码跳过", CONFIG_KEY_BAIDU_AK);
            return null;
        }
        String httpUrl = "http://api.map.baidu.com/geocoding/v3/?address=" + address
                + "&output=json&ret_coordtype=bd09ll&ak=" + ak;
        String json = loadJSON(httpUrl);
        Map map = JSON.parseObject(json, Map.class);
        if (map == null) {
            return null;
        }
        if ("0".equals(map.getOrDefault("status", "500").toString())) {
            Map result = (Map) map.get("result");
            Map location = (Map) result.get("location");
            double bdLng = Double.parseDouble(location.get("lng").toString());
            double bdLat = Double.parseDouble(location.get("lat").toString());
            double[] wgs = bd09ToWgs84(bdLng, bdLat);
            // Locale.ROOT：DecimalFormat 默认取系统 Locale，中文/欧洲环境下小数点会被本地化，
            // 坐标串变成 "116,404" 之类导致下游解析失败；口径固定为点号。
            DecimalFormat df = new DecimalFormat("#.######",
                    DecimalFormatSymbols.getInstance(Locale.ROOT));
            return df.format(wgs[0]) + "," + df.format(wgs[1]);
        }
        onBaiduFailure("地理编码");
        return null;
    }

    /**
     * 逆地理编码（"lng,lat" → addressComponent Map，WGS84 输入）。
     * 沿原 EntCoordSyncJob 语义：入参交换为百度要求的 lat,lng 拼 URL、coordtype=wgs84ll、
     * 结果附 formatted_address；新增 30 分钟本地缓存（仅成功入缓存，原无缓存调用方外呼频次下降，结果幂等不变）。
     */
    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> reverseGeocode(String lngLat) {
        if (lngLat == null || lngLat.trim().isEmpty()) {
            return null;
        }
        CacheValue<Map<String, Object>> cached = reverseCache.get(lngLat);
        if (cached != null && cached.alive()) {
            return cached.value;
        }
        Map<String, Object> result = doReverseGeocode(lngLat);
        if (result != null) {
            reverseCache.put(lngLat, new CacheValue<>(result));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> doReverseGeocode(String lngLat) {
        String ak = currentAk();
        if (ak == null || ak.isEmpty()) {
            log.warn("未配置百度地图AK（参数键 {}），逆地理编码跳过", CONFIG_KEY_BAIDU_AK);
            return null;
        }
        String location = toBaiduOrder(lngLat);
        String httpUrl = "http://api.map.baidu.com/reverse_geocoding/v3/?ak=" + ak
                + "&output=json&coordtype=wgs84ll&location=" + location;
        String json = loadJSON(httpUrl);
        Map map = JSON.parseObject(json, Map.class);
        if (map == null) {
            return null;
        }
        if ("0".equals(map.getOrDefault("status", "500").toString())) {
            Map childMap = (Map) map.get("result");
            Map areaMap = (Map) childMap.get("addressComponent");
            areaMap.put("formatted_address", childMap.getOrDefault("formatted_address", "").toString());
            return areaMap;
        }
        onBaiduFailure("逆地理编码");
        return null;
    }

    /**
     * 驾车路线距离（米，计费距离源 D-66 ②）。
     * 契约序 lng,lat（WGS84）入参，内部先转百度原生 BD09 再交换为 URL 序 lat,lng——
     * 转换后喂入 directionlite 的坐标与历史（BD09 直喂）口径等价，计费距离行为保持。
     */
    @Override
    public Double drivingDistance(String origin, String destination) {
        if (origin == null || destination == null) {
            return null;
        }
        String cacheKey = origin + "|" + destination;
        CacheValue<Double> cached = distanceCache.get(cacheKey);
        if (cached != null && cached.alive()) {
            return cached.value;
        }
        Double distance = doDrivingDistance(origin, destination);
        if (distance != null) {
            distanceCache.put(cacheKey, new CacheValue<>(distance));
        }
        return distance;
    }

    private Double doDrivingDistance(String origin, String destination) {
        String ak = currentAk();
        if (ak == null || ak.isEmpty()) {
            log.warn("未配置百度地图AK（参数键 {}），距离计算跳过", CONFIG_KEY_BAIDU_AK);
            return null;
        }
        String httpUrl = "http://api.map.baidu.com/directionlite/v1/driving?origin="
                + toBaiduOrder(toBd09(origin)) + "&destination="
                + toBaiduOrder(toBd09(destination)) + "&ak=" + ak;
        String json = loadJSON(httpUrl);
        Map map = JSON.parseObject(json, Map.class);
        if (map == null) {
            return null;
        }
        if ("0".equals(map.getOrDefault("status", "500").toString())) {
            Map childMap = (Map) map.get("result");
            JSONArray jsonArray = (JSONArray) childMap.get("routes");
            // status=0 但无可行路线时 routes 可能缺失/为空，直接 get(0) 会抛越界中断调用
            if (jsonArray == null || jsonArray.isEmpty()) {
                log.warn("百度驾车路线返回无 routes，origin={}, destination={}", origin, destination);
                return null;
            }
            JSONObject jsonObject = (JSONObject) jsonArray.get(0);
            return Double.parseDouble(jsonObject.get("distance") == null ? "0" : jsonObject.get("distance").toString());
        }
        onBaiduFailure("驾车路线");
        return null;
    }

    /**
     * 驾车路线（《100》A-02）：后端代理百度 directionlite，AK 全程不出服务端。
     *
     * <p>坐标链与 {@link #drivingDistance} 一致：WGS84 入参 → {@link #toBd09} → BD09 →
     * {@link #toBaiduOrder} 交换为 URL 序 lat,lng。</p>
     *
     * <p><b>本层不缓存</b>：路线含实时路况，30 分钟本地缓存会把拥堵/封路变化固化成旧路线；
     * 《88》§3.3.1 的分层缓存（L1 Caffeine 1min + L2 Redis 24h）建在上层
     * {@code RouteService}/{@code RouteClient}，本客户端只做百度外呼与解析，职责不重叠。</p>
     */
    @Override
    public DrivingRoute drivingRoute(String origin, String destination, String waypoints) {
        if (origin == null || destination == null) {
            return null;
        }
        String ak = currentAk();
        if (ak == null || ak.isEmpty()) {
            log.warn("未配置百度地图AK（参数键 {}），路线规划跳过", CONFIG_KEY_BAIDU_AK);
            return null;
        }
        StringBuilder url = new StringBuilder("http://api.map.baidu.com/directionlite/v1/driving?origin=")
                .append(toBaiduOrder(toBd09(origin)))
                .append("&destination=").append(toBaiduOrder(toBd09(destination)));
        if (waypoints != null && !waypoints.trim().isEmpty()) {
            url.append("&waypoints=").append(toBaiduWaypoints(waypoints));
        }
        url.append("&ak=").append(ak);
        String json = loadJSON(url.toString());
        Map map = JSON.parseObject(json, Map.class);
        if (map == null) {
            return null;
        }
        if ("0".equals(map.getOrDefault("status", "500").toString())) {
            return parseDrivingRoute(map);
        }
        onBaiduFailure("驾车路线");
        return null;
    }

    /** 途经点契约序 "lng,lat|lng,lat" → 百度 URL 序 "lat,lng|lat,lng"（逐点转换） */
    private static String toBaiduWaypoints(String waypoints) {
        String[] points = waypoints.split("\\|");
        StringBuilder sb = new StringBuilder(points.length * 16);
        for (int i = 0; i < points.length; i++) {
            if (i > 0) {
                sb.append('|');
            }
            String point = points[i].trim();
            if (!point.isEmpty()) {
                sb.append(toBaiduOrder(toBd09(point)));
            }
        }
        return sb.toString();
    }

    /**
     * 解析百度 directionlite 响应为出参契约（包级可见，供单测直测解析不走外网）。
     * 结构异常（缺 result/routes）返回 null，不抛异常——调用方按「地图服务不可用」处理。
     */
    static DrivingRoute parseDrivingRoute(Map<?, ?> baiduResponse) {
        Object resultObj = baiduResponse == null ? null : baiduResponse.get("result");
        if (!(resultObj instanceof Map)) {
            return null;
        }
        Object routesObj = ((Map<?, ?>) resultObj).get("routes");
        if (!(routesObj instanceof List) || ((List<?>) routesObj).isEmpty()) {
            return null;
        }
        Object routeObj = ((List<?>) routesObj).get(0);
        if (!(routeObj instanceof Map)) {
            return null;
        }
        Map<?, ?> route = (Map<?, ?>) routeObj;
        DrivingRoute result = new DrivingRoute();
        result.setDistance(toDouble(route.get("distance")));
        result.setDuration(toInteger(route.get("duration")));
        Object polyline = route.get("polyline");
        String line = polyline == null ? "" : polyline.toString().trim();
        // 百度 directionlite v1 驾车响应实际把折线放在 steps[].path（逐段 "lng,lat;lng,lat"），
        // 顶层 route.polyline 常缺失/为空；缺失时按段拼接，去相邻重复点（2026-12-28 单体联调实测）
        if (line.isEmpty()) {
            line = joinStepsPath(route.get("steps"));
        }
        result.setPolyline(line);
        result.syncPolylinePoints();
        // T3 路况（《113》§SPEC-2.1）：路线级 + 逐段 steps 级各取一次，拥堵等级取最大值。
        // 百度 directionlite v1 是否真的返回该字段需联网实测；未返回时保持 null（未知），
        // 由调用方按「未知不触发」处理，绝不回落成「畅通」。
        result.setWorstTrafficLevel(worstTrafficLevel(route));
        result.setTrafficEvent(trafficEvent(route));
        result.setTrafficSummary(trafficSummary(route));
        return result;
    }

    /** 拥堵等级键名候选：同时容忍下划线序与驼峰序（不同版本/文档口径不一致，宁可多读一个键） */
    private static final String[] TRAFFIC_LEVEL_KEYS = {"traffic_condition", "trafficCondition"};

    /** 交通事件键名候选（百度原生事件字段） */
    private static final String[] TRAFFIC_EVENT_KEYS = {"traffic_event", "trafficEvent"};

    /**
     * 《113》原始规格写的 roadCondition/roadCondition 拼法。
     * 该字段语义不明（可能是事件列表，也可能是「畅通/缓行」这类路况描述文本），
     * 因此只在值是集合、或文本命中事件关键词时判为有事件，纯描述文本不算。
     */
    private static final String[] ROAD_CONDITION_KEYS = {"road_condition", "roadCondition"};

    /** 事件关键词：仅这些词才把路况描述文本判成交通事件 */
    private static final String[] EVENT_KEYWORDS = {"封路", "施工", "管制", "事故", "禁行", "阻断", "积水", "封闭"};

    /**
     * 取路线级与 steps 级的最拥堵等级（1~4），无有效值返回 null。
     */
    static Integer worstTrafficLevel(Map<?, ?> route) {
        Integer worst = null;
        for (String key : TRAFFIC_LEVEL_KEYS) {
            worst = max(worst, toTrafficLevel(route.get(key)));
        }
        // road_condition 若回的是数字等级也并入（语义不明，能读出等级就算有效信息）
        for (String key : ROAD_CONDITION_KEYS) {
            worst = max(worst, toTrafficLevel(route.get(key)));
        }
        Object stepsObj = route == null ? null : route.get("steps");
        if (stepsObj instanceof List<?> steps) {
            for (Object stepObj : steps) {
                if (!(stepObj instanceof Map<?, ?> step)) {
                    continue;
                }
                for (String key : TRAFFIC_LEVEL_KEYS) {
                    worst = max(worst, toTrafficLevel(step.get(key)));
                }
                for (String key : ROAD_CONDITION_KEYS) {
                    worst = max(worst, toTrafficLevel(step.get(key)));
                }
            }
        }
        return worst;
    }

    /**
     * 单个值 → 拥堵等级；非法（null / 非数字 / 越界）一律忽略，避免脏响应影响判定。
     *
     * <p>不复用 {@link #toInteger}：那个方法对字符串走 {@code Integer.valueOf} 会抛
     * NumberFormatException，而路况字段的值类型由第三方决定（可能是「严重拥堵」这类描述文本）。</p>
     */
    private static Integer toTrafficLevel(Object value) {
        if (!(value instanceof Number number)) {
            return null;
        }
        int level = number.intValue();
        return level >= 1 && level <= 4 ? level : null;
    }

    private static Integer max(Integer a, Integer b) {
        if (a == null) {
            return b;
        }
        return b == null || a >= b ? a : b;
    }

    /**
     * 判定是否存在交通事件（三态，见 {@link DrivingRoute#getTrafficEvent()}）。
     */
    static Boolean trafficEvent(Map<?, ?> route) {
        Boolean verdict = null;
        for (String key : TRAFFIC_EVENT_KEYS) {
            verdict = mergeEventVerdict(verdict, eventValue(route.get(key)));
        }
        for (String key : ROAD_CONDITION_KEYS) {
            verdict = mergeEventVerdict(verdict, conditionTextEvent(route.get(key)));
        }
        Object stepsObj = route == null ? null : route.get("steps");
        if (stepsObj instanceof List<?> steps) {
            for (Object stepObj : steps) {
                if (!(stepObj instanceof Map<?, ?> step)) {
                    continue;
                }
                for (String key : TRAFFIC_EVENT_KEYS) {
                    verdict = mergeEventVerdict(verdict, eventValue(step.get(key)));
                }
                for (String key : ROAD_CONDITION_KEYS) {
                    verdict = mergeEventVerdict(verdict, conditionTextEvent(step.get(key)));
                }
            }
        }
        return verdict;
    }

    /**
     * 合并多处事件判定：任一处为 true 即 true；全部明确 false 才 false；全缺失才 null。
     */
    private static Boolean mergeEventVerdict(Boolean current, Boolean other) {
        if (Boolean.TRUE.equals(other) || Boolean.TRUE.equals(current)) {
            return Boolean.TRUE;
        }
        if (current == null) {
            return other;
        }
        return current;
    }

    /**
     * 单个事件值 → 三态判定。
     * 列表/对象非空、非空字符串（排除 "0"/"无"）视为有事件；空集合与空白串视为明确无事件。
     */
    private static Boolean eventValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            return map.isEmpty() ? Boolean.FALSE : Boolean.TRUE;
        }
        if (value instanceof List<?> list) {
            return list.isEmpty() ? Boolean.FALSE : Boolean.TRUE;
        }
        String text = value.toString().trim();
        if (text.isEmpty() || "0".equals(text) || "无".equals(text) || "none".equalsIgnoreCase(text)) {
            return Boolean.FALSE;
        }
        return Boolean.TRUE;
    }

    /**
     * road_condition 的文本值 → 三态判定：集合非空即事件；纯文本只在命中事件关键词时算事件，
     * 「畅通/缓行」这类描述返回「明确无事件」。
     */
    private static Boolean conditionTextEvent(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            return map.isEmpty() ? Boolean.FALSE : Boolean.TRUE;
        }
        if (value instanceof List<?> list) {
            return list.isEmpty() ? Boolean.FALSE : Boolean.TRUE;
        }
        String text = value.toString().trim();
        if (text.isEmpty() || "0".equals(text) || "无".equals(text)) {
            return Boolean.FALSE;
        }
        for (String keyword : EVENT_KEYWORDS) {
            if (text.contains(keyword)) {
                return Boolean.TRUE;
            }
        }
        return Boolean.FALSE;
    }

    /**
     * 路况摘要：仅拼路段名与事件文本，超长截断；无任何可展示内容时留空。
     */
    static String trafficSummary(Map<?, ?> route) {
        StringBuilder sb = new StringBuilder();
        appendSummary(sb, route == null ? null : route.get("road_name"), route == null ? null : route.get("roadName"));
        Object stepsObj = route == null ? null : route.get("steps");
        if (stepsObj instanceof List<?> steps) {
            for (Object stepObj : steps) {
                if (!(stepObj instanceof Map<?, ?> step)) {
                    continue;
                }
                appendSummary(sb, step.get("road_name"), step.get("roadName"));
                for (String key : TRAFFIC_EVENT_KEYS) {
                    appendSummary(sb, step.get(key), null);
                }
                for (String key : ROAD_CONDITION_KEYS) {
                    appendSummary(sb, step.get(key), null);
                }
            }
        }
        if (sb.length() > 200) {
            return sb.substring(0, 200);
        }
        return sb.toString();
    }

    private static void appendSummary(StringBuilder sb, Object... values) {
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            String text = value.toString().trim();
            if (text.isEmpty() || "0".equals(text)) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('；');
            }
            sb.append(text);
        }
    }

    /** 拼接 steps[].path 为完整折线；相邻段端点重复只保留一个，异常结构安全跳过 */
    private static String joinStepsPath(Object stepsObj) {
        if (!(stepsObj instanceof List<?> steps) || steps.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        String lastPoint = null;
        for (Object stepObj : steps) {
            if (!(stepObj instanceof Map<?, ?> step)) {
                continue;
            }
            Object pathObj = step.get("path");
            if (pathObj == null || pathObj.toString().trim().isEmpty()) {
                pathObj = step.get("polyline");
            }
            if (pathObj == null) {
                continue;
            }
            for (String segment : pathObj.toString().split(";")) {
                String point = segment.trim();
                if (point.isEmpty() || point.equals(lastPoint)) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(';');
                }
                sb.append(point);
                lastPoint = point;
            }
        }
        return sb.toString();
    }

    private static Double toDouble(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number ? ((Number) value).doubleValue() : Double.valueOf(value.toString());
    }

    private static Integer toInteger(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number ? ((Number) value).intValue() : Integer.valueOf(value.toString());
    }

    /**
     * 契约序 "lng,lat" → 百度 Web 服务 URL 入参序 "lat,lng"（全仓唯一交换点）。
     * 格式非法时抛 IllegalArgumentException（与原 EntCoordSyncJob.parseCoordinate 同语义，
     * 由各调用方既有 catch 兜底）。
     */
    private static String toBaiduOrder(String lngLat) {
        String[] parts = lngLat.split(",");
        if (parts.length < 2) {
            throw new IllegalArgumentException("坐标格式必须为 'lng,lat': " + lngLat);
        }
        return parts[1] + "," + parts[0];
    }

    /**
     * BD09 序 {@code "lng,lat"} → 契约序 WGS84 {@code "lng,lat"}（六位小数，与 {@link #geocode} 输出同格式）。
     *
     * <p>用途：本仓 {@code sys_org} 等网点坐标按 BD09 存（见 netty CoordTransform 同口径），
     * 而 {@link GeoClient} 的入参契约是 WGS84。T3 扫描等「拿网点坐标直接查路况」的场景必须先转一次，
     * 否则会被 {@link #toBd09} 二次偏移（国内约 500m 系统性偏差）。</p>
     *
     * <p>与 {@link #toBd09} 相反，本方法不抛异常：解析失败返回 null，由调用方跳过该条。</p>
     */
    public static String bd09ToWgs84(String lngLat) {
        if (lngLat == null || lngLat.isBlank()) {
            return null;
        }
        String[] parts = lngLat.split(",");
        if (parts.length < 2) {
            return null;
        }
        try {
            double[] wgs = bd09ToWgs84(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim()));
            DecimalFormat df = new DecimalFormat("#.######", DecimalFormatSymbols.getInstance(Locale.ROOT));
            return df.format(wgs[0]) + "," + df.format(wgs[1]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 契约序 "lng,lat"（WGS84）→ BD09 序 "lng,lat"（喂百度 directionlite 前转换；包级供降级直线出参对齐地图坐标系） */
    static String toBd09(String lngLat) {
        String[] parts = lngLat.split(",");
        if (parts.length < 2) {
            throw new IllegalArgumentException("坐标格式必须为 'lng,lat': " + lngLat);
        }
        double[] bd = wgs84ToBd09(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim()));
        return bd[0] + "," + bd[1];
    }

    // ===== 坐标系转换（eviltransform 标准公式；与 itxinfei-logistics-netty CoordTransform 同源，后续可收敛下沉 common） =====

    private static final double GCJ_A = 6378245.0;
    private static final double GCJ_EE = 0.00669342162296594323;
    private static final double BD_X_PI = Math.PI * 3000.0 / 180.0;

    /**
     * 境内外判定：与 {@code itxinfei-logistics-netty CoordTransform#outOfChina} 保持同一口径
     * （eviltransform 标准包围盒，2026-12-12 同步回退；两处需一并修改）。
     *
     * <p>旧版额外用若干矩形“细化”国界，会把乌鲁木齐/兰州/拉萨/昆明/西宁与海南岛判成境外，
     * 已删除。若后续再做边界细化，必须先有权威数据源并在两处同步。</p>
     */
    private static boolean outOfChina(double lng, double lat) {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }

    private static double[] wgs84ToGcj02(double lng, double lat) {
        if (outOfChina(lng, lat)) {
            return new double[]{lng, lat};
        }
        double[] delta = gcj02Offset(lng, lat);
        return new double[]{lng + delta[0], lat + delta[1]};
    }

    private static double[] gcj02ToWgs84(double lng, double lat) {
        if (outOfChina(lng, lat)) {
            return new double[]{lng, lat};
        }
        double[] delta = gcj02Offset(lng, lat);
        return new double[]{lng - delta[0], lat - delta[1]};
    }

    private static double[] gcj02ToBd09(double lng, double lat) {
        double z = Math.sqrt(lng * lng + lat * lat) + 0.00002 * Math.sin(lat * BD_X_PI);
        double theta = Math.atan2(lat, lng) + 0.000003 * Math.cos(lng * BD_X_PI);
        return new double[]{z * Math.cos(theta) + 0.0065, z * Math.sin(theta) + 0.006};
    }

    private static double[] bd09ToGcj02(double lng, double lat) {
        double x = lng - 0.0065;
        double y = lat - 0.006;
        double z = Math.sqrt(x * x + y * y) - 0.00002 * Math.sin(y * BD_X_PI);
        double theta = Math.atan2(y, x) - 0.000003 * Math.cos(x * BD_X_PI);
        return new double[]{z * Math.cos(theta), z * Math.sin(theta)};
    }

    private static double[] wgs84ToBd09(double lng, double lat) {
        double[] gcj = wgs84ToGcj02(lng, lat);
        return gcj02ToBd09(gcj[0], gcj[1]);
    }

    private static double[] bd09ToWgs84(double lng, double lat) {
        double[] gcj = bd09ToGcj02(lng, lat);
        return gcj02ToWgs84(gcj[0], gcj[1]);
    }

    private static double[] gcj02Offset(double lng, double lat) {
        double dLat = transformLat(lng - 105.0, lat - 35.0);
        double dLng = transformLng(lng - 105.0, lat - 35.0);
        double radLat = lat / 180.0 * Math.PI;
        double magic = Math.sin(radLat);
        magic = 1 - GCJ_EE * magic * magic;
        double sqrtMagic = Math.sqrt(magic);
        dLat = (dLat * 180.0) / ((GCJ_A * (1 - GCJ_EE)) / (magic * sqrtMagic) * Math.PI);
        dLng = (dLng * 180.0) / (GCJ_A / sqrtMagic * Math.cos(radLat) * Math.PI);
        return new double[]{dLng, dLat};
    }

    private static double transformLat(double x, double y) {
        double ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    private static double transformLng(double x, double y) {
        double ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }

    /** 百度返回失败（status!=0）时清除 AK 缓存，使下一次调用立即重新读取配置（Key 轮换场景） */
    private void onBaiduFailure(String scene) {
        log.warn("百度地图{}接口返回失败，丢弃AK本地缓存以便重新读取配置", scene);
        akEvict.accept(CONFIG_KEY_BAIDU_AK);
    }

    /**
     * 调用百度服务接口，返回结果 JSON（带连接/读取超时保护）
     */
    private String loadJSON(String httpUrl) {
        StringBuilder json = new StringBuilder();
        HttpURLConnection urlConnection = null;
        try {
            java.net.URL url = URI.create(httpUrl).toURL();
            urlConnection = (HttpURLConnection) url.openConnection();
            urlConnection.setConnectTimeout(CONNECT_TIMEOUT);
            urlConnection.setReadTimeout(READ_TIMEOUT);
            urlConnection.setRequestMethod("GET");
            try (BufferedReader in = new BufferedReader(new InputStreamReader(urlConnection.getInputStream(), "UTF-8"))) {
                String inputLine;
                while ((inputLine = in.readLine()) != null) {
                    json.append(inputLine);
                }
            }
        } catch (MalformedURLException e) {
            log.error("百度地图API URL异常: {}", maskAk(httpUrl), e);
            return "";
        } catch (IOException e) {
            log.error("百度地图API请求IO异常: {}", maskAk(httpUrl), e);
            return "";
        } finally {
            if (urlConnection != null) {
                urlConnection.disconnect();
            }
        }
        log.debug("百度地图响应: {}", json.length());
        return json.toString();
    }

    /**
     * 日志脱敏：URL 中 ak 参数值替换为 ***，防真实第三方凭证进日志
     */
    static String maskAk(String url) {
        return url == null ? null : url.replaceAll("(ak=)[^&]*", "$1***");
    }
}
