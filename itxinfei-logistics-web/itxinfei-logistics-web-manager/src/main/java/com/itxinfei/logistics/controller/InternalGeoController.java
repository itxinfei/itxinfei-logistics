package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.geo.RouteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 地图服务内部端点（《93》§SPEC-3.5：netty 轨迹纠偏逐段调用）。
 *
 * <p><b>为什么不直接复用公开批量端点</b>：{@code /api/geo/driving-route/batch} 由网关注入登录态并挂
 * {@code geo:route:batch} 权限码，netty 是系统态服务、没有用户会话；而该端点的缓存精度是公开档
 * 0.001°（≈111m），M7 段间需要 0.0001°（≈11m）避免相邻段互相污染。所以单开一个内部端点，
 * 与公开端点<b>共用 {@link DrivingRouteBatchSupport} 同一套取路/降级逻辑</b>，只差在入口凭证与默认精度。</p>
 *
 * <p><b>鉴权</b>：不经网关（网关无此路由），由 {@code SameTokenAuthInterceptor} 保护
 * （仅匹配 {@code /internal/**}，见 ManagerSwaggerConfig）；调用方用 SaSameUtil.SAME_TOKEN + tenantId 头。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@Tag(name = "地图服务内部端点（服务间调用）")
@RequestMapping("/internal/geo")
public class InternalGeoController {

    private final RouteService routeService;

    /**
     * 驾车路线批量（内部）：上限 10 对，缺省精度 4（0.0001°），逐条降级不拖垮整批。
     *
     * @param pairs     路线对（复用公开端点的入参契约）
     * @param precision 缓存精度；缺省/非法归一到公开档或 M7 档（RouteCacheKey 只认 3/4）
     */
    @Operation(summary = "驾车路线批量（内部端点，缺省精度 0.0001°，供 netty 轨迹纠偏）")
    @PostMapping("/driving-route/batch")
    public Result drivingRouteBatch(@RequestBody List<GeoController.RoutePair> pairs,
                                    @RequestParam(value = "precision", required = false) Integer precision) {
        if (pairs == null || pairs.isEmpty()) {
            return Result.error(400, "路线对列表不能为空");
        }
        if (pairs.size() > DrivingRouteBatchSupport.MAX_BATCH_SIZE) {
            return Result.error(400, "单次批量路线最多 " + DrivingRouteBatchSupport.MAX_BATCH_SIZE + " 对");
        }
        // M7 段间专用精度：未显式传时用 0.0001°（公开端点缺省 0.001°）
        int effectivePrecision = precision == null ? com.itxinfei.logistics.common.geo.RouteCacheKey.PRECISION_SEGMENT
                : precision;
        return Result.ok().put("data",
                DrivingRouteBatchSupport.execute(routeService, pairs, effectivePrecision));
    }
}
