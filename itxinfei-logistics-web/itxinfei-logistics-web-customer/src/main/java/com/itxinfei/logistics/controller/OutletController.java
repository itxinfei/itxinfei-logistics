package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.feign.AuthOutletFeign;
import com.itxinfei.logistics.feign.OutletOmsFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * 客户端自提到件（A-6 /《108》§4.2）
 *
 * <p>「我的到件」按<b>当前登录会员</b>过滤（{@code oms_order.member_id} + {@code delivery_mode=2} +
 * {@code pickup_arrive_time} 非空），前端不传 orgId 与会员号（2026-12-31 安全订正：
 * 2026-12-28 的「反查最近一笔订单所属网点后返回该网点全部到件」会把同网点其他客户的
 * 收件人手机号与取件码一并下发，双因子全暴露，已废弃）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Slf4j
@Tag(name = "自提到件")
@RestController
@RequestMapping("outlet")
public class OutletController {

    @Autowired
    private OutletOmsFeign outletFeign;

    @Autowired
    private MemberIdentityResolver memberIdentityResolver;

    @Autowired
    private AuthOutletFeign authOutletFeign;

    /**
     * 附近自提点（《55》§6.20 VLG-02）：透传 auth 半径查询，登录态即可、无需会员身份。
     */
    @Operation(summary = "附近自提点（VLG-02）")
    @GetMapping("/nearby")
    public Result nearby(@RequestParam BigDecimal latitude,
                         @RequestParam BigDecimal longitude,
                         @RequestParam(value = "radiusKm", required = false) BigDecimal radiusKm) {
        var rows = authOutletFeign.nearby(latitude, longitude, radiusKm);
        // Feign 降级返回 null 也按正常空态呈现，不让客户端吃 500
        return Result.ok().put("data", rows == null ? List.of() : rows);
    }

    /**
     * 我的到件分页。
     */
    @Operation(summary = "我的到件列表（A-6）")
    @GetMapping("/arrivals")
    public Result arrivals(@RequestParam(value = "statusList", required = false) List<Integer> statusList,
                           @RequestParam(value = "page", defaultValue = "1") Integer page,
                           @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize) {
        String memberId = memberIdentityResolver.requireCurrentMemberId();
        return Result.ok().put("data",
                outletFeign.customerArrivals(memberId, statusList, page, pageSize));
    }
}
