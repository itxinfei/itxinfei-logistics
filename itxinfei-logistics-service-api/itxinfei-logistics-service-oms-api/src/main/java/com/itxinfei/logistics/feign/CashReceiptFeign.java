package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.CashReceiptFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 线下现金收款内部 Feign（C18），对接 itxinfei-logistics-oms /cash-receipt。
 *
 * <p>写入方：web-driver 司机上报；读取/核对方：web-manager 财务核对。
 * 实体在 oms 服务模块，api 包不反向依赖，故出入参用 Map / 基础类型。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = CashReceiptFeignFallback.class, path = "/cash-receipt")
@Hidden
public interface CashReceiptFeign {

    /** 司机上报现金收款（同单幂等） */
    @PostMapping("/submit")
    Result submit(@RequestBody Map<String, Object> body);

    /** 收款登记分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "orderId", required = false) Long orderId,
                @RequestParam(value = "driverId", required = false) Long driverId);

    /** 财务确认收款 */
    @PostMapping("/confirm")
    Result confirm(@RequestBody Map<String, Object> body);

    /** 财务标记争议（原因必填） */
    @PostMapping("/dispute")
    Result dispute(@RequestBody Map<String, Object> body);
}
