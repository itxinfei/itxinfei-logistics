package com.itxinfei.logistics.feign.waybill;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.waybill.fallback.WaybillFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 电子面单 Feign（A-5 /《104》§4.2）—— 三端 BFF → itxinfei-logistics-base。
 */
@FeignClient(value = "itxinfei-logistics-base", fallback = WaybillFeignFallback.class, path = "/waybill")
@Hidden
public interface WaybillFeign {

    /** 主动重生成面单（管理端补打历史面单用） */
    @PostMapping("/generate/{orderId}")
    Result generate(@PathVariable("orderId") Long orderId,
                    @RequestParam(value = "transportOrderNo", required = false) String transportOrderNo,
                    @RequestParam(value = "dispatchTaskId", required = false) Long dispatchTaskId);

    /** 面单分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", defaultValue = "1") int page,
                @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                @RequestParam(value = "orderNo", required = false) String orderNo,
                @RequestParam(value = "status", required = false) Integer status);

    /** 面单详情（含脱敏 HTML） */
    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    /** 按订单号查最近一条面单 */
    @GetMapping("/by-order/{orderNo}")
    Result byOrder(@PathVariable("orderNo") String orderNo);

    /** 按订单 ID 查最近一条面单（含 courierId，供越权校验） */
    @GetMapping("/by-order-id/{orderId}")
    Result byOrderId(@PathVariable("orderId") Long orderId);

    /** 打印（状态置 PRINTED，次数+1） */
    @PostMapping("/{id}/print")
    Result print(@PathVariable("id") Long id);

    /**
     * PDF 字节。出参为 application/pdf 原始流（走 ByteArrayHttpMessageConverter）。
     */
    @GetMapping("/{id}/pdf")
    byte[] pdf(@PathVariable("id") Long id);
}
