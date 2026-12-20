package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.QuotationFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 报价单（FEAT-003）内部 Feign，对接 itxinfei-logistics-oms /quotation。
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = QuotationFeignFallback.class, path = "/quotation")
@Hidden
public interface QuotationFeign {

    /** 新增/修改报价单；body 含 items 明细数组 */
    @PostMapping
    Result save(@RequestBody Map<String, Object> body);

    /** 报价单详情（含明细） */
    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "memberId", required = false) String memberId,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "keyword", required = false) String keyword);

    /** 转协议价，返回新协议ID */
    @PostMapping("/{id}/convert")
    Result convert(@PathVariable("id") Long id);

    /** 作废报价单 */
    @PostMapping("/{id}/void")
    Result voidQuotation(@PathVariable("id") Long id);
}
