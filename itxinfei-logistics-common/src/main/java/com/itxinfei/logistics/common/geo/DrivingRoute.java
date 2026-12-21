package com.itxinfei.logistics.common.geo;

import lombok.Data;

import java.io.Serializable;

/**
 * 驾车路线结果（《100》A-02 后端代理的出参契约）。
 *
 * <p>只暴露前端画路线与列表展示必需的三个字段，百度 directionlite 原生响应里的
 * steps/taxi 等噪声一律不向上透，避免第三方响应结构变动直接穿透到管理端。</p>
 *
 * <p><b>坐标序与坐标系</b>：{@link #polyline} 为百度原生 {@code "lng,lat;lng,lat;..."}
 * （BD09），可直接喂 BMapGL 画线；而 {@code GeoClient} 的入参契约为 WGS84
 * （见 {@link GeoClient} 类注释）。二者坐标系不同是有意为之：出参服务地图渲染，
 * 入参服务后端计费/校验，各自对齐自己的消费方。</p>
 */
@Data
public class DrivingRoute implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 路线总距离（米） */
    private Double distance;

    /** 路线总耗时（秒，含路况预估） */
    private Integer duration;

    /** 路线折线，格式 {@code "lng,lat;lng,lat;..."}（BD09）；无结果时为空串 */
    private String polyline = "";
}
