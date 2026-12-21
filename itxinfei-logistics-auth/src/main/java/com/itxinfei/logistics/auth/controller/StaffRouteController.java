package com.itxinfei.logistics.auth.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.auth.common.R;
import com.itxinfei.logistics.auth.dto.TerminalRouteVO;
import com.itxinfei.logistics.auth.service.TerminalRouteSnapshotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 网点路线快照读取（《110》§2.5 / 《109》§4.3）。经网关访问路径 {@code /api/staff/outlet/route-snapshot/{date}}。
 *
 * <p>网关路由：{@code /api/staff/**} → itxinfei-logistics-auth，StripPrefix=1
 * （见 deploy/apps/route-inventory.md 第 12 条，与 offline-sync 同一条路由）。</p>
 *
 * <p>鉴权：登录态由 auth 全局 SaInterceptor 保障；写操作权限码 {@code sys:outlet:route-snapshot}
 * 于 2026-12-21 签批入库（sys_menu，parent 263 组织架构）。移动端纯角色（司机/快递员/客户）
 * 会被 MobileRoleIsolationInterceptor 拦下，网点操作员需配置非移动端角色并授权。</p>
 *
 * <p><b>范围</b>：只读骨架。快照的生成（末端 TSP 排路、人工微调）属《109》，本控制器无写入口。
 * 当前 dev 库无快照数据，接口返回「该日路线快照尚未生成」业务错误。</p>
 */
@RestController
@RequestMapping("/outlet")
@RequiredArgsConstructor
@Tag(name = "网点路线快照")
public class StaffRouteController {

    private final TerminalRouteSnapshotService terminalRouteSnapshotService;

    /**
     * 按日期预下载当日末端路线离线包（一天 1 份，前端提前一天拉取）。
     */
    @Operation(summary = "预下载当日末端路线离线包（一天1份）")
    @SaCheckPermission("sys:outlet:route-snapshot")
    @GetMapping("/route-snapshot/{date}")
    public R<TerminalRouteVO> routeSnapshot(
            @PathVariable("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return R.success(terminalRouteSnapshotService.getSnapshot(date));
    }
}
