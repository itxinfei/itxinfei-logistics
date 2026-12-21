package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 地图服务代理（《100》A-02）—— 网关前缀 {@code /api/geo}。
 *
 * <p>为什么要有这一层：百度服务端 AK 属第三方凭证，前端零接触（见 {@code MapConfigController}
 * 同类口径）。浏览器要画驾车路线时不再直连 {@code api.map.baidu.com}，而是带上自己的登录态
 * 调本接口，由后端用服务端 AK 外呼百度 directionlite，AK 不出内网。</p>
 *
 * <p><b>路径口径</b>：规格 §SPEC-4.2 定名 {@code /api/geo/route}，故网关为
 * {@code /api/geo/**} 单独开一条路由（StripPrefix=1，下游落 {@code /geo/route}），
 * 与 {@code /api/manager/**}（StripPrefix=2）不同段，变更已登记 route-inventory.md。</p>
 *
 * <p><b>权限</b>：不挂 {@code @SaCheckPermission}——与 {@code /api/manager/map-config-manager}
 * 同为「登录即可用的地图工具」，鉴权已由网关登录态校验兜住；权限码未在需求中签批，不自行发明。</p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@Tag(name = "地图服务代理")
@RequestMapping("geo")
public class GeoController {

    private final GeoClient geoClient;

    /**
     * 驾车路线代理。
     *
     * @param origin      起点 {@code "lng,lat"}（WGS84）
     * @param destination 终点 {@code "lng,lat"}（WGS84）
     * @param waypoints   途经点 {@code "lng,lat|lng,lat"}，可空
     */
    @Operation(summary = "驾车路线（百度 directionlite 后端代理，AK 不下发）")
    @GetMapping("/route")
    public Result route(@RequestParam("origin") String origin,
                        @RequestParam("destination") String destination,
                        @RequestParam(value = "waypoints", required = false) String waypoints) {
        if (StringUtils.isBlank(origin) || StringUtils.isBlank(destination)) {
            return Result.error(400, "起点与终点坐标不能为空");
        }
        String via = StringUtils.isBlank(waypoints) ? null : waypoints.trim();
        try {
            DrivingRoute route = geoClient.drivingRoute(origin.trim(), destination.trim(), via);
            if (route == null) {
                // 未配置 AK / 百度返回失败 / 外部超时，统一按「地图服务不可用」提示，不把第三方错误原文透给前端
                log.warn("[地图代理] 路线获取失败 origin={} destination={} waypoints={}", origin.trim(), destination.trim(), via);
                return Result.error(5000, "地图服务不可用，请稍后重试");
            }
            return Result.ok().put("data", route);
        } catch (IllegalArgumentException e) {
            // 坐标格式非法（实现内部交换坐标系时抛出），回 400 让前端提示用户
            return Result.error(400, e.getMessage());
        }
    }
}
