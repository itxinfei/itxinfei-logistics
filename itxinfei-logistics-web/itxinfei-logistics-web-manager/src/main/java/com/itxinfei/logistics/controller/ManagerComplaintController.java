package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ComplaintFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端客服工单（C19）—— 薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/complaint。
 *
 * <p>权限码落点 sys_menu 按钮行；受理/处理/关闭为后台动作，create 为后台代录（客户端发起走 web-customer）。
 * 状态流转合法性在 oms 服务层由 StateTransitionValidator 把关。</p>
 */
@RestController
@RequestMapping("complaint")
@RequiredArgsConstructor
@Tag(name = "客服工单(C19)")
public class ManagerComplaintController {

    private final ComplaintFeign complaintFeign;

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    @SaCheckPermission("exc:complaint:list")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "source", required = false) Integer source,
                       @RequestParam(value = "type", required = false) String type,
                       @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                       @RequestParam(value = "overdue", required = false) Boolean overdue,
                       @RequestParam(value = "complaintScene", required = false) String complaintScene,
                       @RequestParam(value = "escalationLevel", required = false) Integer escalationLevel) {
        return complaintFeign.page(page, pageSize, orderId, status, source, type, responsibleParty,
                overdue, null, complaintScene, escalationLevel);
    }

    @Operation(summary = "详情")
    @GetMapping("/{id}")
    @SaCheckPermission("exc:complaint:list")
    public Result detail(@PathVariable("id") Long id) {
        return complaintFeign.detail(id);
    }

    @Operation(summary = "后台代录工单")
    @PostMapping("")
    @SaCheckPermission("exc:complaint:create")
    public Result create(@RequestBody ComplaintCreateDTO dto) {
        return complaintFeign.create(dto);
    }

    @Operation(summary = "受理")
    @PutMapping("/{id}/accept")
    @SaCheckPermission("exc:complaint:accept")
    public Result accept(@PathVariable("id") Long id) {
        return complaintFeign.accept(id);
    }

    @Operation(summary = "定责（已受理 → 已定责）")
    @PutMapping("/{id}/fault")
    @SaCheckPermission("exc:complaint:process")
    public Result fault(@PathVariable("id") Long id, @RequestBody ComplaintProcessDTO dto) {
        return complaintFeign.fault(id, dto);
    }

    @Operation(summary = "处理（兼容旧端点，委托定责）")
    @PutMapping("/{id}/process")
    @SaCheckPermission("exc:complaint:process")
    public Result process(@PathVariable("id") Long id, @RequestBody ComplaintProcessDTO dto) {
        return complaintFeign.process(id, dto);
    }

    @Operation(summary = "赔付登记（已定责 → 已赔付）")
    @PutMapping("/{id}/compensate")
    @SaCheckPermission("exc:complaint:process")
    public Result compensate(@PathVariable("id") Long id, @RequestBody ComplaintCompensateDTO dto) {
        return complaintFeign.compensate(id, dto);
    }

    @Operation(summary = "关闭")
    @PutMapping("/{id}/close")
    @SaCheckPermission("exc:complaint:close")
    public Result close(@PathVariable("id") Long id) {
        return complaintFeign.close(id);
    }

    @Operation(summary = "驳回（已提交/已受理 → 已驳回）")
    @PutMapping("/{id}/reject")
    @SaCheckPermission("exc:complaint:cancel")
    public Result reject(@PathVariable("id") Long id, @RequestBody ComplaintRejectDTO dto) {
        return complaintFeign.reject(id, dto);
    }

    @Operation(summary = "取消（兼容旧端点，委托驳回）")
    @PutMapping("/{id}/cancel")
    @SaCheckPermission("exc:complaint:cancel")
    public Result cancel(@PathVariable("id") Long id) {
        return complaintFeign.cancel(id);
    }

    @Operation(summary = "破损转理赔")
    @PostMapping("/{id}/to-claim")
    @SaCheckPermission("exc:complaint:toclaim")
    public Result toClaim(@PathVariable("id") Long id) {
        return complaintFeign.toClaim(id);
    }
}
