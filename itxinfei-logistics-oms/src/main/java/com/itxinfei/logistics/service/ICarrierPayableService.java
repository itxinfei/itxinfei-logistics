package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CarrierPayable;

import java.math.BigDecimal;
import java.time.LocalDate;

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

    /** 按承运商+账期汇总应付金额（月结对账单用） */
    BigDecimal sumAmount(Long carrierId, LocalDate start, LocalDate end, Integer status);
}
