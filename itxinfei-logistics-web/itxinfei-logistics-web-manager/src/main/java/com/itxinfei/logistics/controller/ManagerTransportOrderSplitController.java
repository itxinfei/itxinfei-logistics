package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.WaybillSplitDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端运单拆件（ORD-05）—— 薄转发至 itxinfei-logistics-work，
 * 路径按《82》§PRD-4.2 契约：网关前缀 {@code /api/manager/transport-order/{id}/split}。
 *
 * <p>与 {@link ManagerWaybillSplitMergeController}（合单/拆单解除/留痕）分文件只因为
 * 路径前缀不同：拆件挂 {@code transport-order}，其余挂 {@code waybill-split-merge}。
 * 权限码 {@code order:split}（sys_menu 21205 按钮行，绑角色 1/2，ADMIN 放行 *）。</p>
 */
@RestController
@RequestMapping("transport-order")
@RequiredArgsConstructor
@Tag(name = "运单拆件(ORD-05)")
public class ManagerTransportOrderSplitController {

    private final TransportOrderFeign transportOrderFeign;

    @Operation(summary = "运单拆件（一单多运单：一张待调度运单拆成 N 张子运单）")
    @PostMapping("/{id}/split")
    @SaCheckPermission("order:split")
    public Result split(@PathVariable("id") Long id, @RequestBody WaybillSplitDTO splitDTO) {
        return transportOrderFeign.splitOrder(id, splitDTO);
    }
}
