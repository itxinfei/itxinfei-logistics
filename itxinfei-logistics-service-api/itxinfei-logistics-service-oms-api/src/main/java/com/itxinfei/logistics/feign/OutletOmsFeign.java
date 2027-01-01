package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.OutletArrivalDTO;
import com.itxinfei.logistics.DTO.OutletExceptionCmd;
import com.itxinfei.logistics.DTO.OutletStatsDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.OutletOmsFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 自提点 Feign 契约（A-6 /《108》§4.2）——目标 oms。
 *
 * <p>命名刻意带 {@code Oms} 后缀：auth-api 已有同名 {@code OutletFeign}
 * （指向 auth 的库存端点 {@code /internal/outlet}），同包同名会冲突，故本契约独立命名。</p>
 *
 * <p>调用 oms 内部端点 {@code /outlet/internal/**}（不经网关）。日期参数统一用
 * ISO 字符串 {@code yyyy-MM-dd}，服务端按 {@code LocalDate} 绑定。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = OutletOmsFeignFallback.class, path = "/outlet")
@Hidden
public interface OutletOmsFeign {

    /**
     * 客户端「我的到件」：服务端按会员反查网点。
     */
    @GetMapping("/internal/customer/{memberId}/arrivals")
    PageResponse<OutletArrivalDTO> customerArrivals(@PathVariable("memberId") String memberId,
                                                     @RequestParam(value = "statusList", required = false) List<Integer> statusList,
                                                     @RequestParam(value = "page", defaultValue = "1") Integer page,
                                                     @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize);

    /**
     * 本网点到货分页。
     */
    @GetMapping("/internal/{orgId}/arrivals")
    PageResponse<OutletArrivalDTO> arrivals(@PathVariable("orgId") Long orgId,
                                             @RequestParam(value = "statusList", required = false) List<Integer> statusList,
                                             @RequestParam(value = "page", defaultValue = "1") Integer page,
                                             @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize);

    /**
     * 核销统计（start/end 可空=当天）。
     */
    @GetMapping("/internal/{orgId}/stats")
    OutletStatsDTO stats(@PathVariable("orgId") Long orgId,
                         @RequestParam(value = "start", required = false) String start,
                         @RequestParam(value = "end", required = false) String end);

    /**
     * 拒收登记。
     */
    @PostMapping("/internal/{orderId}/reject")
    Result reject(@PathVariable("orderId") String orderId, @RequestBody(required = false) OutletExceptionCmd cmd);

    /**
     * 退回触发。
     */
    @PostMapping("/internal/{orderId}/return-trigger")
    Result returnTrigger(@PathVariable("orderId") String orderId, @RequestBody(required = false) OutletExceptionCmd cmd);

    /**
     * 改址请求。
     */
    @PostMapping("/internal/{orderId}/redirect")
    Result redirect(@PathVariable("orderId") String orderId, @RequestBody(required = false) OutletExceptionCmd cmd);

    /**
     * 破损登记，返回工单号。
     */
    @PostMapping("/internal/{orderId}/damage")
    Result damage(@PathVariable("orderId") String orderId, @RequestBody(required = false) OutletExceptionCmd cmd);

    /**
     * 自取核销失败锁定状态（Q-V25 人工解封入口，只读；BFF 按 orgId + orderId 查，oms 校验归属）。
     */
    @GetMapping("/internal/{orgId}/arrivals/{orderId}/pickup-lock")
    Result pickupLock(@PathVariable("orgId") Long orgId, @PathVariable("orderId") String orderId);

    /**
     * 人工解除自取失败锁定（Q-V25）：清订单 + 会员两个维度计数。
     *
     * @param orgId     自提点组织ID（归属校验）
     * @param orderId   订单ID
     * @param body      含 operatorId（sys_user.id，仅留痕）
     */
    @PostMapping("/internal/{orgId}/arrivals/{orderId}/pickup-unlock")
    Result pickupUnlock(@PathVariable("orgId") Long orgId, @PathVariable("orderId") String orderId,
                        @RequestBody(required = false) Map<String, String> body);
}
