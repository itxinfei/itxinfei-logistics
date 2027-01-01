package com.itxinfei.logistics.service.routemonthly;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthly;
import com.itxinfei.logistics.entity.routemonthly.WorkCarrierRouteMonthlyBill;

import java.util.Map;

/**
 * 承运商固定路线包月服务（FTL-02）。
 *
 * <p>协议维护 + 月度核销（试算 / 出账 / 确认 / 结算 / 作废）。口径见
 * {@link WorkCarrierRouteMonthly} 与 sql/V20270101_1800_carrier_route_monthly.sql。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface IWorkCarrierRouteMonthlyService {

    /** 协议分页：按承运商 / 线路 / 状态 / 关键字（承运商名、线路名、备注）筛选 */
    Page<WorkCarrierRouteMonthly> pageMonthly(Integer page, Integer pageSize, Long carrierId,
                                              Long transportLineId, Integer status, String keyword);

    /** 新增或编辑协议（已终止不可改；同承运商同线路生效周期不得重叠） */
    WorkCarrierRouteMonthly saveMonthly(WorkCarrierRouteMonthly form, Long operator);

    /** 终止协议（原因必填，不可逆） */
    boolean terminateMonthly(Long id, String reason, Long operator);

    /** 某计费月核销试算（不落库）：趟次、超趟、金额与逐趟明细 */
    Map<String, Object> previewBill(Long monthlyId, String billingMonth);

    /** 某计费月出核销单（同协议同月只允许一张；作废后可重建） */
    WorkCarrierRouteMonthlyBill generateBill(Long monthlyId, String billingMonth, Long operator);

    /** 核销单分页 */
    Page<WorkCarrierRouteMonthlyBill> pageBill(Integer page, Integer pageSize, Long monthlyId,
                                               Long carrierId, String billingMonth, Integer status);

    /** 核销单详情（含逐趟明细） */
    Map<String, Object> billDetail(Long billId);

    /** 确认核销单 0→1 */
    boolean confirmBill(Long billId, Long operator);

    /** 登记结算完成 1→2 */
    boolean settleBill(Long billId, Long operator);

    /** 作废核销单（原因必填，已结算不可作废；作废释放明细趟次） */
    boolean voidBill(Long billId, String reason, Long operator);
}
