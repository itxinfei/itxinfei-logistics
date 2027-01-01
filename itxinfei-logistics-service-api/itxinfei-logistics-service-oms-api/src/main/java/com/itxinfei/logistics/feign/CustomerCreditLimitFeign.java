package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.CustomerCreditLimitFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 客户授信额度内部 Feign（C1 / R1 支付闸门配套），对接 itxinfei-logistics-oms
 * {@code /customer-credit-limit}。
 *
 * <p>仅供调度侧候选过滤批量取汇总；管理端 CRUD 由 web-manager 聚合，不走本 Feign。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-19
 */
@FeignClient(name = "itxinfei-logistics-oms", path = "/customer-credit-limit",
        fallback = CustomerCreditLimitFeignFallback.class)
@Hidden
public interface CustomerCreditLimitFeign {

    /**
     * 批量额度汇总（逗号分隔 clientId）。
     *
     * <p>返回 data 为列表，每项含 clientId/creditAmount/usedAmount/configured；
     * creditAmount 为 null 表示该客户未配置额度（不限额）。</p>
     */
    @GetMapping("/internal/summary")
    Result summarize(@RequestParam(value = "clientIds", required = false) String clientIds);
}
