package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.CarrierRouteMonthlySaveDTO;
import com.itxinfei.logistics.feign.CarrierRouteMonthlyFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 承运商固定路线包月 Feign 熔断降级（FTL-02）。
 *
 * <p>查询类给空态提示，写入类一律返回失败，不允许静默成功。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class CarrierRouteMonthlyFeignFallback implements CarrierRouteMonthlyFeign {

    @Override
    public Result pageMonthly(Integer page, Integer pageSize, Long carrierId,
                              Long transportLineId, Integer status, String keyword) {
        log.warn("远程调用 itxinfei-logistics-work 失败: pageMonthly(carrierId={},lineId={})", carrierId, transportLineId);
        return Result.error("服务降级，包月协议查询失败");
    }

    @Override
    public Result saveMonthly(CarrierRouteMonthlySaveDTO form) {
        log.warn("远程调用 itxinfei-logistics-work 失败: saveMonthly(id={})", form == null ? null : form.getId());
        return Result.error("服务降级，包月协议保存失败");
    }

    @Override
    public Result terminate(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-work 失败: terminate(id={})", id);
        return Result.error("服务降级，包月协议终止失败");
    }

    @Override
    public Result previewBill(Long monthlyId, String billingMonth) {
        log.warn("远程调用 itxinfei-logistics-work 失败: previewBill(monthlyId={},month={})", monthlyId, billingMonth);
        return Result.error("服务降级，月度核销试算失败");
    }

    @Override
    public Result generateBill(Long monthlyId, String billingMonth) {
        log.warn("远程调用 itxinfei-logistics-work 失败: generateBill(monthlyId={},month={})", monthlyId, billingMonth);
        return Result.error("服务降级，月度核销出账失败");
    }

    @Override
    public Result pageBill(Integer page, Integer pageSize, Long monthlyId, Long carrierId,
                           String billingMonth, Integer status) {
        log.warn("远程调用 itxinfei-logistics-work 失败: pageBill(monthlyId={},month={})", monthlyId, billingMonth);
        return Result.error("服务降级，核销单查询失败");
    }

    @Override
    public Result billDetail(Long billId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: billDetail(billId={})", billId);
        return Result.error("服务降级，核销单详情查询失败");
    }

    @Override
    public Result confirmBill(Long billId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: confirmBill(billId={})", billId);
        return Result.error("服务降级，核销单确认失败");
    }

    @Override
    public Result settleBill(Long billId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: settleBill(billId={})", billId);
        return Result.error("服务降级，核销单结算失败");
    }

    @Override
    public Result voidBill(Long billId, String reason) {
        log.warn("远程调用 itxinfei-logistics-work 失败: voidBill(billId={})", billId);
        return Result.error("服务降级，核销单作废失败");
    }
}
