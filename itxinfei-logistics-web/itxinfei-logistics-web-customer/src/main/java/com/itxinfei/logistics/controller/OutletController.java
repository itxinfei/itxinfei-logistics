package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.feign.OutletOmsFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 客户端自提到件（A-6 /《108》§4.2）
 *
 * <p>「我的到件」归属字段统一 {@code oms_order.pickup_org_id}；自提点由服务端按当前登录会员
 * 最近一笔自提点订单反查，前端不传 orgId（2026-12-28 拍板，防任意 orgId 越权）。</p>
 *
 * @author itxinfei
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
