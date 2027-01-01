package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 末端路线查询内部 Feign（web-courier → dispatch，《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>对接 dispatch 的 {@code GET /terminalRoute/today}：读快递员当前剩余停靠点
 * （按 route_seq 升序，含网点坐标），供快递员端展示「接下来按什么顺序跑」。</p>
 *
 * <p>为什么走 dispatch 而不是直连 work：顺序数据虽然落在 work，但「重排」是 dispatch 的职责，
 * 由它统一读同一份口径，避免 web-courier 直连 work 形成第二条取数路径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@FeignClient(name = "${xinfei.feign.dispatch:itxinfei-logistics-dispatch}")
public interface CourierTerminalRouteFeign {

    /**
     * 查快递员今日末端路线。
     *
     * @param courierId 快递员id（sys_user.id）
     * @return 按 route_seq 升序的停靠点；无数据返回空列表
     */
    @GetMapping("/terminalRoute/today")
    List<CourierRoutePointDTO> todayRoute(@RequestParam("courierId") Long courierId);
}
