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
