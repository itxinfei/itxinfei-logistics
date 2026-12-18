/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单导出 Feign 客户端（FEAT-014）
 */
package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.StatementFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 客户对账单（对外口径）内部 Feign —— FEAT-014，对接 itxinfei-logistics-oms /statement。
 *
 * <p>与 {@link FreightBillFeign} 的分工：本接口是<b>客户视角</b>（按 customerId 收敛、排除已作废），
 * 归属校验在调用方 BFF 完成；管理端对账仍走 freight-bill。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = StatementFeignFallback.class, path = "/statement")
@Hidden
public interface StatementFeign {

    /** 客户对账单分页（customerId 必填，排除已作废） */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam("customerId") String customerId,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "billType", required = false) String billType,
                @RequestParam(value = "counterparty", required = false) String counterparty);

    /** 对账单详情（账单头+结算单明细+分项+差异） */
    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    /** 在线确认（0→1，结算单联动） */
    @PostMapping("/{id}/confirm")
    Result confirm(@PathVariable("id") Long id);

    /** 对账异议（→4争议中，原因必填） */
    @PostMapping("/{id}/objection")
    Result objection(@PathVariable("id") Long id,
                     @RequestParam(value = "reason", required = false) String reason);

    /** 对账单导出行（列白名单 + 导出留痕） */
    @GetMapping("/{id}/export")
    Result export(@PathVariable("id") Long id);
}
