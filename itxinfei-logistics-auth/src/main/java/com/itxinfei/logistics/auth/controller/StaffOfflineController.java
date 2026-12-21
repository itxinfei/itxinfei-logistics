package com.itxinfei.logistics.auth.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.auth.common.R;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncDTO;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncVO;
import com.itxinfei.logistics.auth.service.StaffOfflineSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网点离线队列同步（《110》§2.5）。经网关访问路径 {@code /api/staff/outlet/offline-sync}。
 *
 * <p>网关路由：{@code /api/staff/**} → itxinfei-logistics-auth，StripPrefix=1
 * （与其余 {@code /api/<domain>/**} 的 StripPrefix=2 不同段，见 deploy/apps/route-inventory.md 第 12 条）。</p>
 *
 * <p>鉴权：登录态由 auth 全局 SaInterceptor 保障（未登录 401）；接口另受权限码
 * {@code sys:outlet:offline-sync} 保护（《110》§2.5，2026-12-21 签批后入库 sys_menu id=26306，
 * 未授权角色访问返回 403）。移动端纯角色（司机/快递员/客户）还会被 MobileRoleIsolationInterceptor
 * 拦下，故网点操作员需配置非移动端角色并授予该权限码。</p>
 */
@RestController
@RequestMapping("/outlet")
@RequiredArgsConstructor
@Tag(name = "网点离线同步")
public class StaffOfflineController {

    private final StaffOfflineSyncService staffOfflineSyncService;

    /**
     * 批量提交离线队列（≤100 条/批，按 (opType, orderNo) 幂等）。
     */
    @Operation(summary = "批量离线队列提交（≤100条/批，幂等 upsert）")
    @SaCheckPermission("sys:outlet:offline-sync")
    @PostMapping("/offline-sync")
    public R<StaffOfflineSyncVO> offlineSync(@RequestBody(required = false) StaffOfflineSyncDTO dto) {
        return R.success(staffOfflineSyncService.sync(dto));
    }
}
