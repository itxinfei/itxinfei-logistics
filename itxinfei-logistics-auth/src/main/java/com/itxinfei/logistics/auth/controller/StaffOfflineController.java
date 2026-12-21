package com.itxinfei.logistics.auth.controller;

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
 * <p>鉴权：登录态由 auth 全局 SaInterceptor 保障（未登录 401）。<b>权限码 {@code sys:outlet:offline-sync}
 * 尚未签批</b>，故本类暂不加 {@code @SaCheckPermission}；签批落 sys_menu 后补注解即可，
 * 不要在此之前凭空造码。移动端纯角色（司机/快递员/客户）会被 MobileRoleIsolationInterceptor 拦下，
 * 需为网点操作员配置非移动端角色。</p>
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
    @PostMapping("/offline-sync")
    public R<StaffOfflineSyncVO> offlineSync(@RequestBody(required = false) StaffOfflineSyncDTO dto) {
        return R.success(staffOfflineSyncService.sync(dto));
    }
}
