/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单导出 Feign 降级（FEAT-014）
 */
package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.StatementFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 客户对账单（对外口径）Feign 熔断降级 —— FEAT-014
 */
@Slf4j
@Component
public class StatementFeignFallback implements StatementFeign {

    @Override
    public Result page(Integer page, Integer pageSize, String customerId, Integer status,
                       String billType, String counterparty) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: statement.page(customerId={}, status={})",
                customerId, status);
        return Result.error("服务降级，对账单列表获取失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: statement.detail(id={})", id);
        return Result.error("服务降级，对账单详情获取失败");
    }

    @Override
    public Result confirm(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: statement.confirm(id={})", id);
        return Result.error("服务降级，对账单确认失败");
    }

    @Override
    public Result objection(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: statement.objection(id={}, reason={})", id, reason);
        return Result.error("服务降级，对账异议提交失败");
    }

    @Override
    public Result export(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: statement.export(id={})", id);
        return Result.error("服务降级，对账单导出失败");
    }
}
