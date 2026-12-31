package com.itxinfei.logistics.common.geo;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 驾车路线结果（《100》A-02 后端代理的出参契约；《88》§3.3.1 扩展为分层缓存与降级统一出参）。
 *
 * <p>只暴露前端画路线与列表展示必需的字段，百度 directionlite 原生响应里的
 * steps/taxi 等噪声一律不向上透，避免第三方响应结构变动直接穿透到管理端。</p>
 *
 * <p><b>坐标序与坐标系</b>：{@link #polyline} 为百度原生 {@code "lng,lat;lng,lat;..."}
 * （BD09），可直接喂 BMapGL 画线；而 {@code GeoClient} 的入参契约为 WGS84
 * （见 {@link GeoClient} 类注释）。二者坐标系不同是有意为之：出参服务地图渲染，
 * 入参服务后端计费/校验，各自对齐自己的消费方。</p>
 *
 * <p><b>路况字段</b>（{@link #worstTrafficLevel}/{@link #trafficEvent}/{@link #trafficSummary}）：
 * 为 M3 T3「路网/拥堵触发」补，只承载百度原生响应里的路况信息；缺失即 null，语义见各字段注释。</p>
 *
 * <p><b>兼容字段</b>：{@code distance}/{@code duration} 是《100》原始字段，
 * {@code distanceMeters}/{@code durationSeconds}/{@code polylinePoints}/{@code isFallback}
 * 为《88》新增，前者通过 getter 委托后者，保证老前端与老单测零改动。</p>
 */
@Data
public class DrivingRoute implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 路线总距离（米，兼容《100》原字段名） */
    private Double distance;

    /** 路线总耗时（秒，含路况预估，兼容《100》原字段名） */
    private Integer duration;

    /** 路线折线，格式 {@code "lng,lat;lng,lat;..."}（BD09）；无结果时为空串 */
    private String polyline = "";

    /** 路线折线点数组 {@code [[lng,lat], ...]}（BD09），由 {@link #polyline} 解析，供前端按规格消费 */
    private List<List<Double>> polylinePoints = new ArrayList<>();

    /** 降级标记：true=限流/熔断/百度不可达时的 Haversine 直线近似，前端须渲染虚线 + tooltip */
    private Boolean isFallback = false;

    /**
     * 最拥堵等级（《113》§SPEC-2.1 T3）：1 畅通 / 2 缓行 / 3 拥堵 / 4 严重拥堵。
     *
     * <p>取路线级与逐段 steps 级路况的最大值；{@code null} = 百度本次响应未返回路况字段，
     * 调用方**不得**当作「畅通」，否则会把「拿不到数据」误判成「一路畅通」。</p>
     */
    private Integer worstTrafficLevel;

    /**
     * 是否存在交通事件（封路 / 施工 / 管制等）。
     *
     * <p>三态：{@code true}=有事件；{@code false}=百度明确返回无事件；
     * {@code null}=响应未提供该字段（未知，不等于没有）。</p>
     */
    private Boolean trafficEvent;

    /**
     * 路况原始摘要（仅排查用，不参与业务判定）。
     *
     * <p>只保留能安全转字符串的短文本（路段名/事件描述），结构异常时留空，
     * 避免第三方响应结构变动穿透成业务字段。</p>
     */
    private String trafficSummary;

    public Double getDistanceMeters() {
        return distance;
    }

    public void setDistanceMeters(Double distanceMeters) {
        this.distance = distanceMeters;
    }

    public Integer getDurationSeconds() {
        return duration;
    }

    public void setDurationSeconds(Integer durationSeconds) {
        this.duration = durationSeconds;
    }

    /**
     * 同步解析 polyline 字符串为点数组；反序列化或手工构造后调用。
     */
    public void syncPolylinePoints() {
        this.polylinePoints = parsePolyline(this.polyline);
    }

    /** "lng,lat;lng,lat;..." → [[lng,lat], ...]；非法片段跳过，不抛异常 */
    public static List<List<Double>> parsePolyline(String polyline) {
        List<List<Double>> points = new ArrayList<>();
        if (polyline == null || polyline.isEmpty()) {
            return points;
        }
        for (String segment : polyline.split(";")) {
            String[] parts = segment.trim().split(",");
            if (parts.length < 2) {
                continue;
            }
            try {
                points.add(List.of(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim())));
            } catch (NumberFormatException ignore) {
                // 单个非法点跳过，不影响其余折线
            }
        }
        return points;
    }
}
