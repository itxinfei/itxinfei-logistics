package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.PayReconcileFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 渠道对账文件导入与差异比对 Feign 客户端（PAY-04，《138》）。
 *
 * <p>对接 itxinfei-logistics-oms 的 {@code /pay-reconcile} 内部数据服务，
 * 由 web-manager BFF（{@code /api/manager/finance/pay-reconcile/**}）经权限码转发暴露。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = PayReconcileFeignFallback.class,
        path = "/pay-reconcile")
@Hidden
public interface PayReconcileFeign {

    /** 导入渠道账单并生成差异清单 */
    @PostMapping("/import")
    Result importRows(@RequestBody(required = false) Map<String, Object> body);

    /** 对账批次分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "channel", required = false) String channel,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "beginDate", required = false) String beginDate,
                @RequestParam(value = "endDate", required = false) String endDate,
                @RequestParam(value = "keyword", required = false) String keyword);

    /** 对账批次详情 */
    @GetMapping("/{id}")
    Result detail(@PathVariable(name = "id") Long id);

    /** 批次明细分页 */
    @GetMapping("/{id}/details")
    Result details(@PathVariable(name = "id") Long id,
                   @RequestParam(value = "page", required = false) Integer page,
                   @RequestParam(value = "pageSize", required = false) Integer pageSize,
                   @RequestParam(value = "matchStatus", required = false) Integer matchStatus,
                   @RequestParam(value = "keyword", required = false) String keyword);

    /** 确认核对 */
    @PostMapping("/{id}/confirm")
    Result confirm(@PathVariable(name = "id") Long id,
                   @RequestBody(required = false) Map<String, Object> body);
}
