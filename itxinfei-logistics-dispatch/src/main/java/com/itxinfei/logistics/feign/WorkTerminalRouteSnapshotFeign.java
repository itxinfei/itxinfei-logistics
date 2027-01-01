package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 末端路线快照写入 Feign（dispatch → work）。
 *
 * <p>对应 work 内部端点 {@code POST /terminal-route-snapshot/internal/upsert}
 * （无登录态、走 Same-Token，由 common 的 {@code SameTokenRequestInterceptor} 注入）。</p>
 *
 * <p>为什么不并进 {@link WorkCourierRouteFeign}：那个接口的类级 path 是
 * {@code /pickup-dispatch-task}，快照写入属另一资源（{@code terminal_route_snapshot}），
 * 混在一个 Feign 里会让方法级路径绕类级前缀，可读性差。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@FeignClient(name = "itxinfei-logistics-work", path = "/terminal-route-snapshot")
public interface WorkTerminalRouteSnapshotFeign {

    /**
     * 写入/覆盖当日路线快照（幂等）。
     *
     * @param dto 快照内容
     * @return 1=新增 2=覆盖 0=参数不足未写
     */
    @PostMapping("/internal/upsert")
    Integer upsert(@RequestBody TerminalRouteSnapshotDTO dto);
}
