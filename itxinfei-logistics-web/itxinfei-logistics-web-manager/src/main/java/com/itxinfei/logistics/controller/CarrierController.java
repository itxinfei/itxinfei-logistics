package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.feign.carrier.CarrierFeign;
import com.itxinfei.logistics.util.ResultFieldMasker;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 管理端承运商/外协运力池（DSP-2 第一期 / CAP-01）—— 薄转发至 itxinfei-logistics-base，
 * 网关前缀 /api/manager/carrier。
 *
 * <p>权限码用具体码（禁通配：Sa-Token 通配仅对持通配权限的用户生效，
 * 持具体码的普通角色会被误拦 403，2026-10-19 决策留痕口径）。</p>
 */
@RestController
@RequestMapping("carrier")
@RequiredArgsConstructor
@Tag(name = "承运商/外协运力池")
public class CarrierController {

    private final CarrierFeign carrierFeign;

    /**
     * CMP-01③ 保护：证件号仍为脱敏形态（编辑未查看明文直接保存）→ 剔除该字段，
     * 下游按“未提供”处理（MyBatis-Plus 部分更新忽略 null），避免打码串写回库。
     */
    private void dropMaskedLicenseNo(Map<String, Object> body) {
        Object value = body.get("licenseNo");
        if (value instanceof String s && SensitiveMasker.isMasked(s)) {
            body.remove("licenseNo");
        }
    }

    @Operation(summary = "新增/修改承运商")
    @PostMapping
    @SaCheckPermission("base:carrier:save")
    public Result save(@RequestBody Map<String, Object> body) {
        dropMaskedLicenseNo(body);
        return carrierFeign.save(body);
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    @SaCheckPermission("base:carrier:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "code", required = false) String code,
                       @RequestParam(value = "name", required = false) String name,
                       @RequestParam(value = "status", required = false) Integer status) {
        Result result = carrierFeign.page(page, pageSize, code, name, status);
        // CMP-01③：道路运输许可证号展示脱敏；明文经 /{id}/plaintext 授权获取
        ResultFieldMasker.maskFields(result, "licenseNo");
        return result;
    }

    @Operation(summary = "详情（含挂靠车辆/司机）")
    @GetMapping("/{id}")
    @SaCheckPermission("base:carrier:detail")
    public Result detail(@PathVariable("id") Long id) {
        Result result = carrierFeign.detail(id);
        // 含承运商 licenseNo 与挂靠司机 licenseNo，一并脱敏
        ResultFieldMasker.maskFields(result, "licenseNo");
        return result;
    }

    @Operation(summary = "查看证件号明文（敏感操作，独立权限+审计）")
    @GetMapping("/{id}/plaintext")
    @SaCheckPermission("base:carrier:reveal")
    public Result plaintext(@PathVariable("id") Long id) {
        return carrierFeign.detail(id);
    }

    @Operation(summary = "状态流转（1合作中/0暂停/2黑名单）")
    @PostMapping("/{id}/status")
    @SaCheckPermission("base:carrier:disable")
    public Result changeStatus(@PathVariable("id") Long id, @RequestParam("status") Integer status) {
        return carrierFeign.changeStatus(id, status);
    }

    @Operation(summary = "挂靠车辆新增/修改")
    @PostMapping("/truck")
    @SaCheckPermission("base:carrier:save")
    public Result saveTruck(@RequestBody Map<String, Object> body) {
        dropMaskedLicenseNo(body);
        return carrierFeign.saveTruck(body);
    }

    @Operation(summary = "挂靠司机新增/修改")
    @PostMapping("/driver")
    @SaCheckPermission("base:carrier:save")
    public Result saveDriver(@RequestBody Map<String, Object> body) {
        dropMaskedLicenseNo(body);
        return carrierFeign.saveDriver(body);
    }

    @Operation(summary = "运力池查询（合作中承运商的正常车辆）")
    @GetMapping("/capacity")
    @SaCheckPermission("base:carrier:capacity")
    public Result capacity(@RequestParam(value = "keyword", required = false) String keyword,
                           @RequestParam(value = "truckTypeId", required = false) Long truckTypeId,
                           @RequestParam(value = "minLoad", required = false) BigDecimal minLoad) {
        return carrierFeign.capacity(keyword, truckTypeId, minLoad);
    }

    // ===== CAP-01 ④ 线路竞价 =====

    @Operation(summary = "线路竞价-新增/修改报价")
    @PostMapping("/bid")
    @SaCheckPermission("base:carrier:bid")
    public Result bidSave(@RequestBody Map<String, Object> body) {
        return carrierFeign.bidSave(body);
    }

    @Operation(summary = "线路竞价-分页查询")
    @GetMapping("/bid/page")
    @SaCheckPermission("base:carrier:bid")
    public Result bidPage(@RequestParam(value = "page", required = false) Integer page,
                          @RequestParam(value = "pageSize", required = false) Integer pageSize,
                          @RequestParam(value = "lineId", required = false) Long lineId,
                          @RequestParam(value = "carrierId", required = false) Long carrierId,
                          @RequestParam(value = "priceUnit", required = false) Integer priceUnit,
                          @RequestParam(value = "status", required = false) Integer status) {
        return carrierFeign.bidPage(page, pageSize, lineId, carrierId, priceUnit, status);
    }

    @Operation(summary = "线路竞价-启用/停用（1启用 0停用）")
    @PostMapping("/bid/{id}/status")
    @SaCheckPermission("base:carrier:bid")
    public Result bidStatus(@PathVariable("id") Long id, @RequestParam("status") Integer status) {
        return carrierFeign.bidStatus(id, status);
    }

    @Operation(summary = "线路竞价-择优比价")
    @GetMapping("/bid/compare")
    @SaCheckPermission("base:carrier:bid")
    public Result bidCompare(@RequestParam("lineId") Long lineId,
                             @RequestParam(value = "priceUnit", required = false) Integer priceUnit,
                             @RequestParam(value = "maxHours", required = false) BigDecimal maxHours) {
        return carrierFeign.bidCompare(lineId, priceUnit, maxHours);
    }

    @Operation(summary = "线路竞价-中标（同线路唯一）")
    @PostMapping("/bid/{id}/award")
    @SaCheckPermission("base:carrier:bid")
    public Result bidAward(@PathVariable("id") Long id) {
        return carrierFeign.bidAward(id);
    }

    // ===== CAP-01 合同台账 =====

    @Operation(summary = "承运商合同-新增/修改")
    @PostMapping("/contract")
    @SaCheckPermission("base:carrier:contract")
    public Result contractSave(@RequestBody Map<String, Object> body) {
        return carrierFeign.contractSave(body);
    }

    @Operation(summary = "承运商合同-列表")
    @GetMapping("/contract/list")
    @SaCheckPermission("base:carrier:contract")
    public Result contractList(@RequestParam("carrierId") Long carrierId) {
        return carrierFeign.contractList(carrierId);
    }

    @Operation(summary = "承运商合同-终止（原因必填）")
    @PostMapping("/contract/{id}/terminate")
    @SaCheckPermission("base:carrier:contract")
    public Result contractTerminate(@PathVariable("id") Long id, @RequestParam("reason") String reason) {
        return carrierFeign.contractTerminate(id, reason);
    }
}
