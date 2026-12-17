package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ExceptionClaimFeign;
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
 * 管理端异常理赔（EXC-01）—— 薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/exception-claim。
 *
 * <p>三角色分离（卡 B）：客服登记/取消、运营调度定责、财务赔付；ADMIN 全量。
 * 权限码落点 sys_menu 按钮行（25701~25705）。</p>
 */
@RestController
@RequestMapping("exception-claim")
@RequiredArgsConstructor
@Tag(name = "异常理赔(EXC-01)")
public class ManagerExceptionClaimController {

    private final ExceptionClaimFeign exceptionClaimFeign;

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    @SaCheckPermission("exc:claim:list")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                       @RequestParam(value = "exceptionType", required = false) String exceptionType,
                       @RequestParam(value = "overdue", required = false) Boolean overdue) {
        return exceptionClaimFeign.page(page, pageSize, orderId, status, responsibleParty, exceptionType, overdue);
    }

    @Operation(summary = "导出理赔留痕")
    @GetMapping("/export")
    @SaCheckPermission("exc:claim:list")
    public Result export(@RequestParam(value = "orderId", required = false) Long orderId,
                         @RequestParam(value = "status", required = false) Integer status,
                         @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                         @RequestParam(value = "exceptionType", required = false) String exceptionType,
                         @RequestParam(value = "overdue", required = false) Boolean overdue) {
        return exceptionClaimFeign.export(orderId, status, responsibleParty, exceptionType, overdue);
    }

    @Operation(summary = "登记理赔")
    @PostMapping("")
    @SaCheckPermission("exc:claim:register")
    public Result register(@RequestBody ExceptionClaimRegisterDTO dto) {
        return exceptionClaimFeign.register(dto);
    }

    @Operation(summary = "定责")
    @PutMapping("/{id}/responsibility")
    @SaCheckPermission("exc:claim:responsibility")
    public Result confirmResponsibility(@PathVariable("id") Long id,
                                        @RequestBody ExceptionClaimConfirmDTO dto) {
        return exceptionClaimFeign.confirmResponsibility(id, dto);
    }

    @Operation(summary = "赔付确认")
    @PutMapping("/{id}/compensate")
    @SaCheckPermission("exc:claim:compensate")
    public Result compensate(@PathVariable("id") Long id,
                             @RequestBody ExceptionClaimCompensateDTO dto) {
        return exceptionClaimFeign.compensate(id, dto);
    }

    @Operation(summary = "取消理赔")
    @PutMapping("/{id}/cancel")
    @SaCheckPermission("exc:claim:cancel")
    public Result cancel(@PathVariable("id") Long id) {
        return exceptionClaimFeign.cancel(id);
    }
}
