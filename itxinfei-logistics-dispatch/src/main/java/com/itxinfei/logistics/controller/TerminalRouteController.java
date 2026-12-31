package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.TerminalRouteResult;
import com.itxinfei.logistics.service.ITerminalRouteService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 末端路径（TSP）重算与查询（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>权限在 BFF 收敛：管理端经 web-manager 的 {@code dispatch:ops:rerun} 触发、
 * 快递员端经 web-courier 登录态查今日路线，本控制器不做重复鉴权（同 {@code RoutePlanController} 惯例）。</p>
 *
 * @author itxinfei
 * @since 2026-12-31
 */
@Slf4j
@RestController
@RequestMapping("/terminalRoute")
public class TerminalRouteController {

    @Autowired
    private ITerminalRouteService terminalRouteService;

    /**
     * 重算某快递员的剩余末端路线。
     *
     * @param courierId 快递员id（sys_user.id）
     * @param reason    触发原因（COURIER_ROUTE_DEVIATE/MANUAL，缺省 MANUAL）
     * @return 处理结论
     */
    @PostMapping("/recalculate")
    public TerminalRouteResult recalculate(@RequestParam("courierId") Long courierId,
                                           @RequestParam(value = "reason", required = false) String reason) {
        String actualReason = reason == null || reason.isBlank()
                ? ITerminalRouteService.REASON_MANUAL : reason;
        log.info("[末端路线] 收到重算请求: courierId={}, reason={}", courierId, actualReason);
        return terminalRouteService.recalculate(courierId, actualReason);
    }

    /**
     * 查快递员当前末端路线（按 route_seq 升序）。
     *
     * @param courierId 快递员id
     * @return 停靠点列表（含网点坐标），无数据返回空列表
     */
    @GetMapping("/today")
    public List<CourierRoutePointDTO> todayRoute(@RequestParam("courierId") Long courierId) {
        return terminalRouteService.todayRoute(courierId);
    }
}
