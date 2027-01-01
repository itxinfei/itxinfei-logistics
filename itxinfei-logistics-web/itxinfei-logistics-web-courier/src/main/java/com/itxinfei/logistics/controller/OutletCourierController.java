package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.OutletExceptionCmd;
import com.itxinfei.logistics.feign.OutletOmsFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 网点员工自提操作（A-6 /《108》§4.2）
 *
 * <p>到货列表与异常登记均以「当前登录人所属网点」为唯一归属过滤，前端不传 orgId；
 * oms 侧再校验 {@code order.pickup_org_id == operatorOrgId}，双重防越权。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Slf4j
@Tag(name = "网点自提操作")
@RestController
@RequestMapping("courier/outlet")
public class OutletCourierController {

    @Autowired
    private OutletOmsFeign outletFeign;

    /**
     * 本网点到货列表。
     */
    @Operation(summary = "本网点到货列表（A-6）")
    @GetMapping("/arrivals")
    public Result arrivals(@RequestParam(value = "statusList", required = false) List<Integer> statusList,
                           @RequestParam(value = "page", defaultValue = "1") Integer page,
                           @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize) {
        Long orgId = RequestContext.getOrgId();
        if (orgId == null) {
            return Result.error(400, "未识别所属网点");
        }
        return Result.ok().put("data", outletFeign.arrivals(orgId, statusList, page, pageSize));
    }

    /**
     * 拒收登记。
     */
    @Operation(summary = "网点拒收登记（A-6）")
    @PostMapping("/{orderId}/reject")
    public Result reject(@PathVariable("orderId") String orderId,
                        @RequestBody(required = false) OutletExceptionCmd cmd) {
        return delegate(outletFeign.reject(orderId, fill(cmd)));
    }

    /**
     * 退回触发（手动）。
     */
    @Operation(summary = "网点退回触发（A-6）")
    @PostMapping("/{orderId}/return-trigger")
    public Result returnTrigger(@PathVariable("orderId") String orderId,
                                @RequestBody(required = false) OutletExceptionCmd cmd) {
        return delegate(outletFeign.returnTrigger(orderId, fill(cmd)));
    }

    /**
     * 改址登记。
     */
    @Operation(summary = "网点改址登记（A-6）")
    @PostMapping("/{orderId}/redirect")
    public Result redirect(@PathVariable("orderId") String orderId,
                           @RequestBody(required = false) OutletExceptionCmd cmd) {
        return delegate(outletFeign.redirect(orderId, fill(cmd)));
    }

    /**
     * 破损登记（自动建客服工单）。
     */
    @Operation(summary = "网点破损登记（A-6）")
    @PostMapping("/{orderId}/damage")
    public Result damage(@PathVariable("orderId") String orderId,
                         @RequestBody(required = false) OutletExceptionCmd cmd) {
        Result remote = outletFeign.damage(orderId, fill(cmd));
        if (remote == null || !"0".equals(String.valueOf(remote.get("code")))) {
            log.warn("[网点自提] 破损登记失败: orderId={}, result={}", orderId, remote);
            return remote != null ? remote : Result.error("自提点服务暂不可用，请稍后重试");
        }
        // oms 返回工单号，单独回传（其余动作无 data 负载）
        return Result.ok().put("complaintNo", remote.get("complaintNo"));
    }

    /**
     * 补操作人身份：客户端只传业务字段，operatorId/orgId 一律由服务端注入。
     */
    private OutletExceptionCmd fill(OutletExceptionCmd cmd) {
        OutletExceptionCmd actual = cmd == null ? new OutletExceptionCmd() : cmd;
        actual.setOperatorId(RequestContext.getUserId());
        actual.setOperatorOrgId(RequestContext.getOrgId());
        return actual;
    }

    /**
     * Feign 结果透传：oms 返回失败或熔断降级时原样回给端侧，不静默成功。
     */
    private Result delegate(Result remote) {
        if (remote == null || !"0".equals(String.valueOf(remote.get("code")))) {
            log.warn("[网点自提] 远程登记失败: result={}", remote);
            return remote != null ? remote : Result.error("自提点服务暂不可用，请稍后重试");
        }
        return Result.ok().put("data", remote.get("data"));
    }
}
