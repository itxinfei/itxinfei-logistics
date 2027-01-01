package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CustomerCreditFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RPT-07 客户价值报表（《79》卡 E ⑤）—— 管理端薄转发至 itxinfei-logistics-oms。
 *
 * <p>权限拆两个：看数 {@code report:customer-credit:page}；
 * 归集会重写整张快照（覆盖式），单独收 {@code report:customer-credit:rebuild}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("report/customer-credit")
@RequiredArgsConstructor
@Tag(name = "客户价值报表")
public class ReportCustomerCreditController {

    private final CustomerCreditFeign customerCreditFeign;

    /**
     * 重新归集客户价值（按区间覆盖式重算）。
     */
    @Operation(summary = "客户价值归集（覆盖式）")
    @PostMapping("/rebuild")
    @SaCheckPermission("report:customer-credit:rebuild")
    public Result rebuild(@RequestParam(value = "startDate", required = false) String startDate,
                          @RequestParam(value = "endDate", required = false) String endDate) {
        return customerCreditFeign.rebuild(startDate, endDate);
    }

    /**
     * 客户价值列表（金额倒序，附等级阈值）。
     */
    @Operation(summary = "客户价值列表")
    @GetMapping("/page")
    @SaCheckPermission("report:customer-credit:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "level", required = false) Integer level) {
        return customerCreditFeign.page(page, pageSize, level);
    }

    /**
     * 单客户按月趋势。
     */
    @Operation(summary = "客户价值趋势（按月）")
    @GetMapping("/trend")
    @SaCheckPermission("report:customer-credit:page")
    public Result trend(@RequestParam("clientId") String clientId,
                        @RequestParam(value = "months", required = false) Integer months) {
        return customerCreditFeign.trend(clientId, months);
    }
}
