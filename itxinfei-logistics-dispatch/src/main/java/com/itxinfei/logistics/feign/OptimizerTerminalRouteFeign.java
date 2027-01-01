package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.OptimizerTerminalRouteRequest;
import com.itxinfei.logistics.DTO.OptimizerTerminalRouteResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 末端 TSP 求解 Feign（dispatch → optimizer，对接 {@code POST /api/v1/optimizer/routes/solve}）。
 *
 * <p>optimizer 无 *-api 模块（同 {@link NettyAlarmFeign} 的处置），请求/响应 DTO 在 dispatch 内自带，
 * 字段与 optimizer 端逐一对应。</p>
 *
 * <p><b>不带 fallback</b>：调用失败（超时/5xx/连不上）直接抛异常，由
 * {@code TerminalRouteServiceImpl} 捕获后降级本地贪心——这正是《109》§SPEC-0 的兜底入口，
 * 做成 fallback 反而会把「失败」伪装成「空响应」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@FeignClient(name = "itxinfei-logistics-optimizer")
public interface OptimizerTerminalRouteFeign {

    /**
     * 求解末端路线。
     *
     * @param request 点标识 + 距离矩阵 + 起点下标
     * @return 求解结论；无解时 {@code status=FAILED}（HTTP 200），不抛异常
     */
    @PostMapping("/api/v1/optimizer/routes/solve")
    OptimizerTerminalRouteResponse solveTerminalRoute(@RequestBody OptimizerTerminalRouteRequest request);
}
