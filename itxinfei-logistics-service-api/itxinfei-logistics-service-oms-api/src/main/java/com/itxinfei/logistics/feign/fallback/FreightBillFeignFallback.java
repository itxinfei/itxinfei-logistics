package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.FreightBillFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 运费账单（对账）Feign 熔断降级
 */
@Slf4j
@Component
public class FreightBillFeignFallback implements FreightBillFeign {

    @Override
    public Result generate(String customerId, String periodStart, String periodEnd, String counterparty) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: generate(customerId={}, period={}~{})", customerId, periodStart, periodEnd);
        return Result.error("服务降级，账单生成失败");
    }

    @Override
    public Result generateByPeriod(String periodStart, String periodEnd) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: generateByPeriod(period={}~{})", periodStart, periodEnd);
        return Result.error("服务降级，批量出账失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String billNo, String customerId, Integer status,
                       String billType, String counterparty) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: page(page={}, pageSize={}, billNo={}, customerId={}, status={}, billType={}, counterparty={})",
                page, pageSize, billNo, customerId, status, billType, counterparty);
        return Result.error("服务降级，账单列表获取失败");
    }

    @Override
    public Result reconcile(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: reconcile(id={})", id);
        return Result.error("服务降级，对账视图获取失败");
    }

    @Override
    public Result confirm(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: confirm(id={})", id);
        return Result.error("服务降级，账单确认失败");
    }

    @Override
    public Result writeOff(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: writeOff(id={})", id);
        return Result.error("服务降级，账单核销失败");
    }

    @Override
    public Result voidBill(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: voidBill(id={}, reason={})", id, reason);
        return Result.error("服务降级，账单作废失败（结算单未释放，请稍后重试）");
    }

    @Override
    public Result dispute(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: dispute(id={}, reason={})", id, reason);
        return Result.error("服务降级，账单转争议失败");
    }

    @Override
    public Result resolveDispute(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: resolveDispute(id={})", id);
        return Result.error("服务降级，账单解除争议失败");
    }

    @Override
    public Result diff(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: diff(id={})", id);
        return Result.error("服务降级，账期毛利对账数据获取失败");
    }

    @Override
    public Result markDiffReason(Long id, String reason, String note) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: markDiffReason(id={}, reason={})", id, reason);
        return Result.error("服务降级，差异原因标记失败");
    }

    @Override
    public Result receivableAging(String endDate) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: receivableAging(endDate={})", endDate);
        return Result.error("服务降级，账期回款报表获取失败");
    }

    @Override
    public Result badDebt(String endDate) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: badDebt(endDate={})", endDate);
        return Result.error("服务降级，坏账账龄报表获取失败");
    }

    @Override
    public Result lock(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: lock(id={})", id);
        return Result.error("服务降级，账单锁定失败");
    }

    @Override
    public Result unlock(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: unlock(id={}, reason={})", id, reason);
        return Result.error("服务降级，账单反锁失败（锁定状态未变更，请稍后重试）");
    }
}
