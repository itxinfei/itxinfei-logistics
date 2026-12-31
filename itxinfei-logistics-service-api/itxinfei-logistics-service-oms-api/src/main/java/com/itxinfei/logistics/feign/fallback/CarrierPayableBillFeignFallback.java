package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CarrierPayableBillFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 承运商对账单 Feign 熔断降级（FEAT-015）
 *
 * <p>对账单是付款凭据，降级必须留告警：漏出的账期可通过既有 monthly-summary 视图核对后补生成
 * （generate 幂等，可安全重放）。</p>
 */
@Slf4j
@Component
public class CarrierPayableBillFeignFallback implements CarrierPayableBillFeign {

    @Override
    public Result generate(Long carrierId, String month) {
        log.warn("[对账单降级] oms 不可用，generate(carrierId={}, month={})", carrierId, month);
        return Result.error("服务降级，对账单生成失败");
    }

    @Override
    public Result generateByPeriod(String periodStart, String periodEnd) {
        log.warn("[对账单降级] oms 不可用，generateByPeriod(period={}~{})", periodStart, periodEnd);
        return Result.error("服务降级，批量出账失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String billNo, Long carrierId, Integer status) {
        log.warn("[对账单降级] oms 不可用，page(page={}, pageSize={}, billNo={}, carrierId={}, status={})",
                page, pageSize, billNo, carrierId, status);
        return Result.error("服务降级，对账单列表获取失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("[对账单降级] oms 不可用，detail(id={})", id);
        return Result.error("服务降级，对账单详情获取失败");
    }

    @Override
    public Result confirm(Long id, String remark) {
        log.warn("[对账单降级] oms 不可用，confirm(id={})", id);
        return Result.error("服务降级，对账单确认失败");
    }

    @Override
    public Result addDiff(Long id, Long payableId, String amount, String reason, String remark) {
        log.warn("[对账单降级] oms 不可用，addDiff(id={}, payableId={}, amount={}, reason={})",
                id, payableId, amount, reason);
        return Result.error("服务降级，差异行追加失败");
    }

    @Override
    public Result removeDiff(Long diffId) {
        log.warn("[对账单降级] oms 不可用，removeDiff(diffId={})", diffId);
        return Result.error("服务降级，差异行删除失败");
    }

    @Override
    public Result lock(Long id) {
        log.warn("[对账单降级] oms 不可用，lock(id={})", id);
        return Result.error("服务降级，对账单锁定失败");
    }

    @Override
    public Result unlock(Long id, String reason) {
        log.warn("[对账单降级] oms 不可用，unlock(id={}, reason={})", id, reason);
        return Result.error("服务降级，对账单反锁失败（锁定状态未变更，请稍后重试）");
    }
}
