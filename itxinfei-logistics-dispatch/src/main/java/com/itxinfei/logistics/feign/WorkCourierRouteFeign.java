package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.TerminalRoutePlanPointDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 快递员末端路线内部 Feign（dispatch → work）。
 *
 * <p>对接 work 的两个内部端点（无登录态、走 Same-Token，由 common 的
 * {@code SameTokenRequestInterceptor} 统一注入）：</p>
 * <ul>
 *   <li>{@code GET /pickup-dispatch-task/internal/courier-route}：读剩余停靠点（含网点坐标）；</li>
 *   <li>{@code POST /pickup-dispatch-task/internal/route-plan}：回写新的 route_seq/planned_arrive_time。</li>
 * </ul>
 *
 * <p>为什么不直接用 {@code PickupDispatchTaskFeign}：回写只涉及「顺序 + 预计到达」，
 * 走 updateById 会撞 work 的状态流转校验；读也需要带出网点坐标与 seq，
 * 专用内部端点口径更贴合，避免把查询逻辑散在 dispatch。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@FeignClient(name = "itxinfei-logistics-work", path = "/pickup-dispatch-task")
public interface WorkCourierRouteFeign {

    /**
     * 查快递员剩余末端停靠点。
     *
     * @param courierId 快递员id（sys_user.id）
     * @return 按 route_seq 升序的停靠点（未排线的排最后）；无数据返回空列表
     */
    @GetMapping("/internal/courier-route")
    List<CourierRoutePointDTO> listCourierRoutePoints(@RequestParam("courierId") Long courierId);

    /**
     * 回写末端路线顺序与预计到达时间。
     *
     * @param courierId 快递员id
     * @param points    新的顺序明细
     * @return 实际更新的任务数
     */
    @PostMapping("/internal/route-plan")
    Integer saveCourierRoutePlan(@RequestParam("courierId") Long courierId,
                                 @RequestBody List<TerminalRoutePlanPointDTO> points);
}
