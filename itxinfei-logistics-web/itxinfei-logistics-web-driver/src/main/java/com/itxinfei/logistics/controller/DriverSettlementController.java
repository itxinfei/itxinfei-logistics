package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DriverSettlementFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 司机端「我的结算」只读页。
 *
 * <p>数据来自 work 侧 {@code driver-settlement} 趟次结算单，本接口不生成、不审核、不付款 ——
 * 司机只读自己的账，生成/审核/打款仍走后台财务，避免 App 出现能改钱的入口。</p>
 *
 * <p>只查本人：driverId 一律取登录态（{@link RequestContext#getUserId()}，与司机端其它接口同口径），
 * 请求里没有 driverId 入参；参数里带了也不认，<b>详情必须校验归属</b>，
 * 否则改个 id 就能看别人的工资条。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-21
 */
@Slf4j
@RestController
@RequestMapping("business/settlement")
@RequiredArgsConstructor
@ResponseBody
@Tag(name = "司机端-我的结算")
public class DriverSettlementController {

    private final DriverSettlementFeign driverSettlementFeign;

    /**
     * 我的结算单分页。status 留空表示全部（0待审核 / 1已审核 / 2已打款，口径见 work 侧）。
     */
    @Operation(summary = "我的结算单分页")
    @GetMapping("my")
    public Result my(@RequestParam(value = "page", required = false) Integer page,
                     @RequestParam(value = "pageSize", required = false) Integer pageSize,
                     @RequestParam(value = "status", required = false) Integer status,
                     @RequestParam(value = "periodStart", required = false) String periodStart,
                     @RequestParam(value = "periodEnd", required = false) String periodEnd) {
        Long driverId = currentDriverId();
        if (driverId == null) {
            return Result.error(401, "登录已过期，请重新登录");
        }
        // R-web-driver-009：分页参数统一走项目口径（默认 1/10、上限 500），
        // 避免 App 传 page=0 / pageSize=100000 时把下游打穿或返回异常页
        return driverSettlementFeign.page(
                PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize),
                null, driverId, status, periodStart, periodEnd);
    }

    /**
     * 结算单详情。只允许看自己的单子，别人的单按"不存在"处理，不泄露单据是否存在。
     */
    @Operation(summary = "结算单详情（仅本人）")
    @GetMapping("{id}")
    public Result detail(@PathVariable("id") Long id) {
        Long driverId = currentDriverId();
        if (driverId == null) {
            return Result.error(401, "登录已过期，请重新登录");
        }
        Result r = driverSettlementFeign.detail(id);
        if (r == null) {
            return Result.error("结算单查询失败，请稍后重试");
        }
        Object data = r.get("data");
        if (!(data instanceof Map)) {
            return r;
        }
        Object owner = ((Map<?, ?>) data).get("driverId");
        if (owner == null || !String.valueOf(driverId).equals(String.valueOf(owner))) {
            // 不返回 403，避免被用来探测单号是否存在
            return Result.error("结算单不存在");
        }
        return r;
    }

    private Long currentDriverId() {
        // 统一用 IdUtils 口径解析登录态用户 id（与批 2 idutils 决策一致），解析不到按未登录处理
        return IdUtils.parseOrNull(RequestContext.getUserId());
    }
}
