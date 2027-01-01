package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.OutletArrivalDTO;
import com.itxinfei.logistics.DTO.OutletExceptionCmd;
import com.itxinfei.logistics.DTO.OutletStatsDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IOutletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 自提点内部端点（BFF 专用，A-6 /《108》§4.2）
 *
 * <p>供 BFF（web-courier/web-manager/web-customer）经 Feign 调用：{@code /outlet/internal/**}
 * 不经网关暴露（网关无此路由），入站凭证由调用方 Feign 出站拦截器注入 Same-Token
 * （同 {@code OrderInternalController} 口径）。</p>
 *
 * <p>承载异常件 4 类流转（拒收/退回触发/改址/破损）、到货分页与核销统计；只写 oms 自有字段。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Slf4j
@RestController
@RequestMapping("/outlet/internal")
@Tag(name = "自提点内部端点（BFF 专用）")
public class OutletInternalController {

    private final IOutletService outletService;

    public OutletInternalController(IOutletService outletService) {
        this.outletService = outletService;
    }

    /**
     * 客户端「我的到件」：服务端按会员最近一笔自提点订单反查网点，前端不传 orgId。
     */
    @Operation(summary = "客户自提到货列表（A-6）")
    @GetMapping("/internal/customer/{memberId}/arrivals")
    public PageResponse<OutletArrivalDTO> customerArrivals(
            @PathVariable("memberId") String memberId,
            @RequestParam(value = "statusList", required = false) List<Integer> statusList,
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize) {
        IPage<OutletArrivalDTO> result = outletService.customerArrivals(memberId, statusList, page, pageSize);
        return PageResponse.<OutletArrivalDTO>builder()
                .items(result.getRecords())
                .pagesize((int) result.getSize())
                .page((int) result.getCurrent())
                .counts(result.getTotal())
                .build();
    }

    /**
     * 本网点到货分页（归属字段 {@code pickup_org_id}）。
     */
    @Operation(summary = "自提到货列表（A-6）")
    @GetMapping("/{orgId}/arrivals")
    public PageResponse<OutletArrivalDTO> arrivals(
            @PathVariable("orgId") Long orgId,
            @RequestParam(value = "statusList", required = false) List<Integer> statusList,
            @RequestParam(value = "page", defaultValue = "1") Integer page,
            @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize) {
        IPage<OutletArrivalDTO> result = outletService.arrivals(orgId, statusList, page, pageSize);
        return PageResponse.<OutletArrivalDTO>builder()
                .items(result.getRecords())
                .pagesize((int) result.getSize())
                .page((int) result.getCurrent())
                .counts(result.getTotal())
                .build();
    }

    /**
     * 核销统计（§3.4 四项）；start/end 缺省为当天 [00:00, 次日 00:00)。
     */
    @Operation(summary = "自提核销统计（A-6）")
    @GetMapping("/{orgId}/stats")
    public OutletStatsDTO stats(
            @PathVariable("orgId") Long orgId,
            @RequestParam(value = "start", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam(value = "end", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end) {
        return outletService.stats(orgId, start == null ? null : start.atStartOfDay(),
                end == null ? null : end.plusDays(1).atStartOfDay());
    }

    /**
     * 拒收登记。
     */
    @Operation(summary = "网点拒收登记（A-6）")
    @PostMapping("/{orderId}/reject")
    public Result reject(@PathVariable("orderId") String orderId,
                        @RequestBody(required = false) OutletExceptionCmd cmd) {
        outletService.reject(requireCmd(cmd, orderId));
        return Result.ok();
    }

    /**
     * 退回触发（手动）。
     */
    @Operation(summary = "网点退回触发（A-6）")
    @PostMapping("/{orderId}/return-trigger")
    public Result returnTrigger(@PathVariable("orderId") String orderId,
                                @RequestBody(required = false) OutletExceptionCmd cmd) {
        outletService.returnTrigger(requireCmd(cmd, orderId));
        return Result.ok();
    }

    /**
     * 改址请求（目标自提点）。
     */
    @Operation(summary = "网点改址登记（A-6）")
    @PostMapping("/{orderId}/redirect")
    public Result redirect(@PathVariable("orderId") String orderId,
                           @RequestBody(required = false) OutletExceptionCmd cmd) {
        outletService.redirect(requireCmd(cmd, orderId));
        return Result.ok();
    }

    /**
     * 破损登记（自动建客服工单），返回工单号。
     */
    @Operation(summary = "网点破损登记（A-6）")
    @PostMapping("/{orderId}/damage")
    public Result damage(@PathVariable("orderId") String orderId,
                         @RequestBody(required = false) OutletExceptionCmd cmd) {
        String complaintNo = outletService.damage(requireCmd(cmd, orderId));
        return Result.ok().put("complaintNo", complaintNo);
    }

    /**
     * 自取核销失败锁定状态（Q-V25 人工解封入口，只读）。
     *
     * <p>连续校验失败达阈值后 {@code PickupVerifyAttemptGuard} 会按订单 + 会员维度锁定，
     * 锁定期内直接拒绝核销；本端点供网点端/管理端查看锁定状态与剩余时间。</p>
     */
    @Operation(summary = "自取锁定状态查询（Q-V25）")
    @GetMapping("/{orgId}/arrivals/{orderId}/pickup-lock")
    public Result pickupLock(@PathVariable("orgId") Long orgId,
                             @PathVariable("orderId") String orderId) {
        try {
            return Result.ok().put("data", outletService.queryPickupLock(orgId, orderId));
        } catch (XfException e) {
            log.warn("[自取锁定] 查询被拒 orgId={}, orderId={}, msg={}", orgId, orderId, e.getMessage());
            return Result.error(e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("[自取锁定] 查询失败 orgId={}, orderId={}", orgId, orderId, e);
            return Result.error(500, "查询取件锁定状态失败");
        }
    }

    /**
     * 人工解除自取核销失败锁定（Q-V25，2026-12-31 拍板）。
     *
     * <p>清理订单维度 + 会员维度计数，避免「解了这单、会员换单还被锁」。
     * 操作人由调用方注入，仅留痕不参与鉴权（鉴权在上游 BFF 权限码）。</p>
     */
    @Operation(summary = "人工解除自取锁定（Q-V25）")
    @PostMapping("/{orgId}/arrivals/{orderId}/pickup-unlock")
    public Result pickupUnlock(@PathVariable("orgId") Long orgId,
                               @PathVariable("orderId") String orderId,
                               @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body == null ? null : body.get("operatorId");
        try {
            return Result.ok().put("data", outletService.unlockPickupLock(orgId, orderId, operatorId));
        } catch (XfException e) {
            log.warn("[自取锁定] 解除被拒 orgId={}, orderId={}, msg={}", orgId, orderId, e.getMessage());
            return Result.error(e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("[自取锁定] 解除失败 orgId={}, orderId={}", orgId, orderId, e);
            return Result.error(500, "解除取件锁定失败");
        }
    }

    /**
     * 校验请求体并把路径上的 orderId 注入 cmd（客户端传值不采信，防篡改）。
     */    private static OutletExceptionCmd requireCmd(OutletExceptionCmd cmd, String orderId) {
        if (cmd == null) {
            throw new com.itxinfei.logistics.common.exception.XfException("请求体不能为空");
        }
        cmd.setOrderId(orderId);
        return cmd;
    }
}
