package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CarrierPayable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 承运商应付服务（《79》卡 D ①）
 *
 * <p>职责边界：只做"应付归集与状态流转"，不碰支付、不开发票（卡 D 明确挂起）。</p>
 */
public interface ICarrierPayableService extends IService<CarrierPayable> {

    /**
     * 生成应付（幂等：同租户同运输任务只落一行）。
     *
     * @param tranOrderId 干线运输任务 id
     * @param carrierId   承运商 id（外协）
     * @param truckId     承运车辆 id，可空
     * @return 新建记录；已存在或参数不全返回 null
     */
    CarrierPayable generate(Long tranOrderId, Long carrierId, Long truckId, Long operatorId);

    /** 确认（0→1）：金额核对完成 */
    boolean confirm(Long id, Long operatorId, String remark);

    /** 核销（1→2）：已并入对账单并结清 */
    boolean writeOff(Long id, Long operatorId);

    /** 分页查询 */
    IPage<CarrierPayable> page(Integer page, Integer pageSize, String payableNo, Long carrierId, Integer status);

    /**
     * 按月取应付明细（《79》卡 F ② 承运商绩效取数用）。
     *
     * <p>按应付创建时间归属月份：应付在任务交付时生成，创建月份即该趟的结算归属月。
     * 返回全量行（不分页），供聚合层在内存里 join 任务准时与理赔数据。</p>
     *
     * @param month 月份 yyyy-MM，空则取当前月
     */
    List<CarrierPayable> monthDetail(String month);

    /** 按承运商+账期汇总应付金额（月结对账单用） */
    BigDecimal sumAmount(Long carrierId, LocalDate start, LocalDate end, Integer status);

    /**
     * 承运商月结对账单（《79》卡 D ④）：按承运商 + 自然月实时汇总其应付。
     *
     * <p>不落"对账单"表：应付明细（oms_carrier_payable）本身可追溯，再存一份账单头
     * 只会与明细状态漂移（明细核销后账单头金额就失真）；对账单以导出件为准，
     * 每次导出写 oms_export_log 留痕。</p>
     *
     * @param carrierId 承运商 id（必填）
     * @param month     月份，yyyy-MM；空则取当前月
     * @return { carrierId, month, payableCount, totalAmount, pendingCount, pendingAmount,
     *           confirmedCount, confirmedAmount, writtenOffCount, writtenOffAmount,
     *           unconfirmedAmount（未确认=待确认金额，对账重点核这块）, items }
     */
    Map<String, Object> monthlySummary(Long carrierId, String month);

    /**
     * 承运商月结对账单导出（字段白名单，行数据不落库但要写导出留痕）。
     *
     * @param carrierId  承运商 id
     * @param month      月份 yyyy-MM
     * @param operatorId 操作人 id（写 oms_export_log.operator_id）
     * @return 行数据，key 为中文列名，顺序由白名单决定
     */
    List<Map<String, Object>> exportRows(Long carrierId, String month, Long operatorId);
}
