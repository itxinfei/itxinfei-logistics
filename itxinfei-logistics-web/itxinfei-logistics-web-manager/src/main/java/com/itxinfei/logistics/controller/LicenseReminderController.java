package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.license.LicenseReminderDto;
import com.itxinfei.logistics.feign.license.LicenseReminderFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端证照到期提醒（CMP-01）—— 薄转发至 itxinfei-logistics-base，网关前缀 /api/manager/license-reminder。
 *
 * <p>权限码与 base 侧接口一一对应；处理人取当前登录账号（Sa-Token），前端无需传。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@RestController
@RequestMapping("license-reminder")
@RequiredArgsConstructor
@Tag(name = "证照到期提醒")
public class LicenseReminderController {

    private final LicenseReminderFeign licenseReminderFeign;

    @Operation(summary = "分页查询证照到期提醒")
    @GetMapping("/page")
    @SaCheckPermission("base:license-reminder:page")
    public PageResponse<LicenseReminderDto> page(
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
            @RequestParam(value = "sourceType", required = false) Integer sourceType,
            @RequestParam(value = "licenseType", required = false) String licenseType,
            @RequestParam(value = "level", required = false) Integer level,
            @RequestParam(value = "status", required = false) Integer status,
            @RequestParam(value = "ownerId", required = false) String ownerId) {
        return licenseReminderFeign.page(page, pageSize, sourceType, licenseType, level, status, ownerId);
    }

    @Operation(summary = "处理提醒（登记新到期日自动消警）")
    @PutMapping("/{id}/deal")
    @SaCheckPermission("base:license-reminder:deal")
    public Result deal(@PathVariable("id") String id,
                       @RequestBody(required = false) Map<String, String> body) {
        Long operatorId = StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
        return licenseReminderFeign.deal(id, operatorId == null ? null : operatorId.toString(), body);
    }
}
