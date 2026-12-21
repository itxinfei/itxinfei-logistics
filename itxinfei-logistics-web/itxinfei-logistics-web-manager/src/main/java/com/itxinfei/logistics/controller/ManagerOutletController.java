package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.outlet.OutletAggregatorFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 网点库存汇总（K1，《107》§SPEC-4.1，大屏/网点管理页用）。
 *
 * <p>聚合层无网关路由，统一在这里收口：权限码 {@code sys:outlet:list}（与 auth 只读网点接口同口径），
 * 数据经聚合层转 auth 内部端点，不在 BFF 直连 auth。</p>
 */
@Slf4j
@Tag(name = "网点库存汇总")
@RestController
@RequestMapping("/outlet")
public class ManagerOutletController {

    @Autowired
    private OutletAggregatorFeign outletAggregatorFeign;

    @Operation(summary = "三级网点库存汇总树")
    @GetMapping("/summary")
    @SaCheckPermission("sys:outlet:list")
    public Result summary() {
        return Result.ok().put("data", outletAggregatorFeign.summary());
    }
}
