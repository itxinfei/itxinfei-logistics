package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.PayRefundApplyFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 退款申请两级审批登记态 Feign 客户端（PAY-03，《137》）。
 *
 * <p>对接 itxinfei-logistics-oms 的 {@code /pay-refund-apply} 内部数据服务，
 * 由 web-manager BFF（{@code /api/manager/pay-refund/**}）经权限码转发暴露。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = PayRefundApplyFeignFallback.class,
        path = "/pay-refund-apply")
@Hidden
public interface PayRefundApplyFeign {

    /** 退款申请分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "status", required = false) String status,
                @RequestParam(value = "orderId", required = false) String orderId,
                @RequestParam(value = "keyword", required = false) String keyword,
                @RequestParam(value = "beginTime", required = false) String beginTime,
                @RequestParam(value = "endTime", required = false) String endTime);

    /** 退款申请详情 */
    @GetMapping("/{id}")
    Result detail(@PathVariable(name = "id") Long id);

    /** 发起退款申请（落库为待初审） */
    @PostMapping("/submit")
    Result submit(@RequestBody(required = false) Map<String, Object> body);

    /** 初审 */
    @PostMapping("/{id}/first")
    Result firstReview(@PathVariable(name = "id") Long id,
                       @RequestBody(required = false) Map<String, Object> body);

    /** 终审 */
    @PostMapping("/{id}/final")
    Result finalReview(@PathVariable(name = "id") Long id,
                       @RequestBody(required = false) Map<String, Object> body);

    /** 作废 */
    @PostMapping("/{id}/cancel")
    Result cancel(@PathVariable(name = "id") Long id,
                  @RequestBody(required = false) Map<String, Object> body);

    /** 登记线下退款（不调用渠道 API） */
    @PostMapping("/{id}/record")
    Result recordOffline(@PathVariable(name = "id") Long id,
                         @RequestBody(required = false) Map<String, Object> body);
}
