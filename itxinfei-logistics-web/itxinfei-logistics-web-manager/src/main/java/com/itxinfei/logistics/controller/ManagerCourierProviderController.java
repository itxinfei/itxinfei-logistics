package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.courier.CourierProviderDTO;
import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.feign.courier.CourierProviderFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端多快递渠道配置（111《111》§SPEC-2.2 台账维护入口）。
 *
 * <p>渠道表在 base 域，BFF 只做鉴权与转发；配额用满被扫描任务自动停用后，
 * 运营在这里改限额或重新启用，不必再连库改数据。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@RestController
@RequestMapping("courier-provider-manager")
@Tag(name = "管理端-多快递渠道")
@RequiredArgsConstructor
public class ManagerCourierProviderController {

    private final CourierProviderFeign courierProviderFeign;

    @Operation(summary = "渠道清单（含停用项、配额用量、实现是否已注册）")
    @GetMapping("/list")
    @SaCheckPermission("base:courier-provider:list")
    public List<CourierProviderDTO> list() {
        return courierProviderFeign.list();
    }

    @Operation(summary = "修改渠道配置（名称/启停/优先级/月限额/预警阈值）")
    @PostMapping("/update")
    @SaCheckPermission("base:courier-provider:edit")
    public CourierProviderDTO update(@Valid @RequestBody CourierProviderDTO dto) {
        CourierProviderDTO saved = courierProviderFeign.update(dto);
        if (saved == null) {
            throw new XfException("渠道配置保存失败：基础服务不可用或渠道不存在", 400);
        }
        return saved;
    }

    @Operation(summary = "手动触发一次配额扫描（与每 10 分钟的定时任务同一套逻辑）")
    @PostMapping("/quota-scan")
    @SaCheckPermission("base:courier-provider:scan")
    public QuotaScanResult quotaScan() {
        return courierProviderFeign.quotaScan();
    }
}
