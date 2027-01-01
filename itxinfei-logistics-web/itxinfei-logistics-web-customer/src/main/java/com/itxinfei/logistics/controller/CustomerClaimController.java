package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.feign.ExceptionClaimFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 货主端「异常理赔」自助发起。
 *
 * <p>后台的 EXC-01 理赔原本只由客服登记（oms 侧 register 只校验订单存在、不校验归属），
 * 所以货主自助发起<b>必须在 BFF 侧收口归属</b>：一律先过 {@link OrderAccess#requireOwned(String)}，
 * 非本人订单在进入 oms 之前就被拒，避免有人拿别人的订单号刷理赔单。</p>
 *
 * <p>只开放「发起」和「查本单理赔进度」，不放定责、赔付、撤销 ——
 * 定责和打款是客服与财务的动作，货主端出现这些入口等于让当事人自己判自己赢。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-21
 */
@Slf4j
@RestController
@RequestMapping("claim")
@RequiredArgsConstructor
@ResponseBody
@Tag(name = "货主端-异常理赔")
public class CustomerClaimController {

    private final OrderAccess orderAccess;
    private final ExceptionClaimFeign exceptionClaimFeign;

    /**
     * 发起理赔。orderId 必填且必须是当前会员名下的订单。
     */
    @Operation(summary = "发起异常理赔（仅本人订单）")
    @PostMapping("")
    public Result register(@RequestBody ExceptionClaimRegisterDTO dto) {
        if (dto == null || dto.getOrderId() == null) {
            return Result.error(400, "请先选择要理赔的运单");
        }
        // 归属校验唯一入口：不是本人订单直接抛 403，不进入 oms
        orderAccess.requireOwned(String.valueOf(dto.getOrderId()));
        Result r = exceptionClaimFeign.register(dto);
        if (r == null) {
            return Result.error("理赔提交失败，请稍后重试");
        }
        return r;
    }

    /**
     * 查本单的理赔进度。同样先校验订单归属，再按 orderId 过滤。
     */
    @Operation(summary = "查询本单理赔进度（仅本人订单）")
    @GetMapping("by-order")
    public Result byOrder(@RequestParam("orderId") Long orderId,
                          @RequestParam(value = "page", required = false) Integer page,
                          @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        orderAccess.requireOwned(String.valueOf(orderId));
        Result r = exceptionClaimFeign.page(
                page == null ? 1 : page,
                pageSize == null ? 10 : pageSize,
                orderId, null, null, null, null);
        if (r == null) {
            return Result.error("理赔进度查询失败，请稍后重试");
        }
        return r;
    }
}
