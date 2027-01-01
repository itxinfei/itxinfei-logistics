package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ComplaintFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客服工单统计报表（《86》§SPEC-5.1，Q-X64）—— 管理端聚合层。
 *
 * <p>口径全部在 itxinfei-logistics-oms（{@code ComplaintServiceImpl#stats}）：闭环率、处理时长 P50/P95、
 * 责任方分布、月度趋势、超期未处理；本层只做转发与权限码把关，不做二次计算，避免两端算出不一致。</p>
 *
 * <p>权限码 {@code report:complaint:view}（前缀统一 {@code report:}，与《08》登记口径一致）；
 * 菜单/按钮落库脚本见 {@code sql/V20261226_1300_complaint_report_perm.sql}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@RestController
@RequestMapping("report/complaint")
@RequiredArgsConstructor
@Tag(name = "客服工单统计报表(Q-X64)")
public class ReportComplaintController {

    private final ComplaintFeign complaintFeign;

    /**
     * 工单统计报表。
     *
     * @param fromMonth 起始月 yyyy-MM（含），可空=近 6 个月
     * @param toMonth   结束月 yyyy-MM（含），可空=当月
     */
    @Operation(summary = "工单统计报表（闭环率/P50·P95/责任方分布/月度趋势/超期未处理）")
    @GetMapping
    @SaCheckPermission("report:complaint:view")
    public Result stats(@RequestParam(value = "fromMonth", required = false) String fromMonth,
                        @RequestParam(value = "toMonth", required = false) String toMonth) {
        return complaintFeign.stats(fromMonth, toMonth);
    }
}
