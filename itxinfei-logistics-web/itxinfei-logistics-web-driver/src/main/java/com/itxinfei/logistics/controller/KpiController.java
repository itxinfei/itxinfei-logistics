package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.DriverKpiFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 司机端「我的绩效」只读页（《79》卡 F ④）。
 *
 * <p>只查本人：driverId 一律取登录态（{@code RequestContext.getUserId()}，
 * 与司机端其它接口同一口径），请求里没有 driverId 入参，
 * 参数里带了也不认 —— 越权看别人绩效在 App 上没有任何界面需要它。</p>
 *
 * <p>数据来自 work 侧月度快照，本接口不做任何重算；
 * 当月没归集过就返回 {@code collected=false}，页面显示"本月还没出结果"，
 * 不能拿 0 冒充"全部准时"。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Slf4j
@RestController
@RequestMapping("kpi")
@RequiredArgsConstructor
@ResponseBody
@Tag(name = "司机端-我的绩效")
public class KpiController {

    private final DriverKpiFeign driverKpiFeign;

    @Operation(summary = "我的月度绩效（只读本人快照）")
    @GetMapping("my")
    public Result my(@RequestParam(value = "month", required = false) String month) {
        Long driverId;
        try {
            driverId = Long.valueOf(RequestContext.getUserId());
        } catch (Exception e) {
            // 登录态缺失或不是数字：直接拒绝，不猜一个司机出来
            return Result.error(401, "登录已过期，请重新登录");
        }

        Result page = driverKpiFeign.page(1, 1, month, driverId);
        List<Map<String, Object>> rows = dataList(page);
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("month", StringUtils.isBlank(month) ? null : month.trim());
        vo.put("driverId", driverId);
        vo.put("collected", !rows.isEmpty());
        vo.put("scorecard", rows.isEmpty() ? null : rows.get(0));
        vo.put("scopeNote", "按月归集：作废作业不计，准时率分母只含有实际到达时间的作业；"
                + "±2σ 波动仅提示，不参与扣罚，也不改结算金额。");
        return Result.ok(vo);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> dataList(Result result) {
        if (result == null) {
            return new ArrayList<>();
        }
        Object data = result.get("data");
        if (data instanceof List) {
            return (List<Map<String, Object>>) data;
        }
        return new ArrayList<>();
    }
}
