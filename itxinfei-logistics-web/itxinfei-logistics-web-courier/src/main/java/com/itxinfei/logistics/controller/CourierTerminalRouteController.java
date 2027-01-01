package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CourierTerminalRouteFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 快递员今日末端路线（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>展示口径：返回当前剩余取派件停靠点，按 {@code route_seq} 升序——这个顺序就是
 * 智能重排（或人工重排）后的执行顺序；未排线的任务排在最后。</p>
 *
 * <p>身份口径：courierId 一律取登录态 {@link RequestContext#getUserId()}，不接受前端传参，
 * 避免越权看他人路线（与 {@code CourierTaskAccess} 同精神）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@RestController
@RequestMapping("courier/terminal-route")
@Tag(name = "快递员末端路线")
public class CourierTerminalRouteController {

    private final CourierTerminalRouteFeign terminalRouteFeign;

    public CourierTerminalRouteController(CourierTerminalRouteFeign terminalRouteFeign) {
        this.terminalRouteFeign = terminalRouteFeign;
    }

    /**
     * 查当前快递员的今日末端路线。
     *
     * <p>dispatch 不可用时 Feign 会抛异常，这里明确回 503 文案，让前端能展示失败态并重试，
     * 而不是被通用 500 吞掉。</p>
     */
    @Operation(summary = "今日末端路线（按执行顺序）")
    @GetMapping("/today")
    public Result today() {
        Long courierId = IdUtils.parseOrNull(RequestContext.getUserId());
        if (courierId == null) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        try {
            List<CourierRoutePointDTO> points = terminalRouteFeign.todayRoute(courierId);
            return Result.ok().put("data", points == null ? List.of() : points);
        } catch (Exception e) {
            log.error("[末端路线] 查询失败: courierId={}", courierId, e);
            return Result.error(503, "末端路线暂不可用，请稍后重试");
        }
    }
}
