package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OutletOmsFeign;
import com.itxinfei.logistics.feign.outlet.OutletAggregatorFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

    @Autowired
    private OutletOmsFeign outletFeign;

    @Operation(summary = "三级网点库存汇总树")
    @GetMapping("/summary")
    @SaCheckPermission("sys:outlet:list")
    public Result summary() {
        return Result.ok().put("data", outletAggregatorFeign.summary());
    }

    /**
     * 自提核销统计（A-6 /《108》§3.4）：start/end 为 ISO 日期，缺省按当天。
     */
    @Operation(summary = "自提核销统计（A-6）")
    @GetMapping("/{orgId}/stats")
    @SaCheckPermission("sys:outlet:list")
    public Result stats(@PathVariable("orgId") Long orgId,
                        @RequestParam(value = "start", required = false) String start,
                        @RequestParam(value = "end", required = false) String end) {
        return Result.ok().put("data", outletFeign.stats(orgId, start, end));
    }

    /**
     * 自提到货明细（A-6 /《108》§3.4，**只读**）：管理端网点作业页。
     *
     * <p>异常登记（拒收/退回/改址/破损）不在管理端开放——那四类要求登录用户绑定本网点
     * （oms 侧强制校验 operatorOrgId == pickup_org_id），故写端点只挂在 web-courier。
     * 本端点仅按 orgId 查询，供镇/县看到货与核销进度。</p>
     */
    @Operation(summary = "自提到货明细分页（A-6，只读）")
    @GetMapping("/{orgId}/arrivals")
    @SaCheckPermission("sys:outlet:list")
    public Result arrivals(@PathVariable("orgId") Long orgId,
                          @RequestParam(value = "statusList", required = false) List<Integer> statusList,
                          @RequestParam(value = "page", defaultValue = "1") Integer page,
                          @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize) {
        return Result.ok().put("data", outletFeign.arrivals(orgId, statusList, page, pageSize));
    }
}
