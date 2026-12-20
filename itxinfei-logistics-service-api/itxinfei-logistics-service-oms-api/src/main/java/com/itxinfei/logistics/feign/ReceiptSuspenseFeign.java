package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ReceiptSuspenseFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 回单缺失挂账内部 Feign（FEAT-028），对接 itxinfei-logistics-oms /receipt-suspense。
 *
 * <p>写入方：web-courier 签收链（回单缺失时登记）；读取方：管理端 BFF（挂账清单/导出）。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = ReceiptSuspenseFeignFallback.class, path = "/receipt-suspense")
@Hidden
public interface ReceiptSuspenseFeign {

    @GetMapping("/blocking")
    Result blocking(@RequestParam("orderId") Long orderId);

    /** 登记回单缺失挂账（幂等） */
    @PostMapping("/register")
    Result register(@RequestBody Map<String, Object> body);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "orderId", required = false) Long orderId,
                @RequestParam(value = "reason", required = false) String reason);

    /** 处理挂账（已补传/已核销，解除结算阻断） */
    @PostMapping("/handle")
    Result handle(@RequestBody Map<String, Object> body);
}
