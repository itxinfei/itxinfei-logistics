package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ManagerCustomerCreditLimitFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 客户授信额度管理端内部 Feign，对接 itxinfei-logistics-oms {@code /customer-credit-limit}。
 *
 * <p>供 itxinfei-logistics-web-manager 薄转发：管理端页面只与 web-manager 交互，
 * web-manager 再经本 Feign 聚合 oms 数据。调度侧取汇总走
 * {@link CustomerCreditLimitFeign#summarize(String)}，两条链路分开。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-19
 */
@FeignClient(value = "itxinfei-logistics-oms", path = "/customer-credit-limit",
        fallback = ManagerCustomerCreditLimitFeignFallback.class)
@Hidden
public interface ManagerCustomerCreditLimitFeign {

    /** 分页（含每条已用额度） */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "clientId", required = false) String clientId);

    /** 单客户汇总（编辑回显） */
    @GetMapping("/summary")
    Result summary(@RequestParam("clientId") String clientId);

    /** 新增 */
    @PostMapping("/save")
    Result save(@RequestBody Map<String, Object> body);

    /** 修改（不含状态） */
    @PostMapping("/update")
    Result update(@RequestBody Map<String, Object> body);

    /** 启用/冻结（1正常 0冻结） */
    @PostMapping("/status")
    Result changeStatus(@RequestParam("id") Long id, @RequestParam("status") Integer status);

    /** 删除（逻辑删除） */
    @PostMapping("/delete")
    Result remove(@RequestParam("id") Long id);
}
