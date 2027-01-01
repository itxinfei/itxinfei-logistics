package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;
import com.itxinfei.logistics.service.ITerminalRouteSnapshotService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 末端路线快照写入（内部端点，《109》§4.3 / 《110》§2.5）。
 *
 * <p>供 dispatch 末端 TSP 求解回写 {@code route_seq} 后调用，落
 * {@code terminal_route_snapshot}；网点员工端再经 auth
 * {@code GET /api/staff/outlet/route-snapshot/{date}} 预下载离线包。</p>
 *
 * <p>无登录态校验但走 Same-Token（与 {@code PickupDispatchTaskController} 的
 * {@code /internal/**} 系列同惯例）：Feign 走 {@code /__svc/} 回环前缀，
 * 由 common 的 {@code SameTokenRequestInterceptor} 注入令牌。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@RestController
@RequestMapping("terminal-route-snapshot")
@RequiredArgsConstructor
public class TerminalRouteSnapshotController {

    private final ITerminalRouteSnapshotService terminalRouteSnapshotService;

    /**
     * 写入/覆盖当日路线快照（幂等）。
     *
     * @param dto 快照内容（date / courierId 必填）
     * @return 1=新增 2=覆盖已有快照 0=参数不足未写
     */
    @Operation(summary = "写入末端路线快照（内部，幂等）")
    @PostMapping("/internal/upsert")
    public Integer upsert(@RequestBody TerminalRouteSnapshotDTO dto) {
        return terminalRouteSnapshotService.upsert(dto);
    }
}
