package com.itxinfei.logistics.service.carrier;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.carrier.CarrierKpiDto;
import com.itxinfei.logistics.entity.carrier.CarrierKpiMonth;

import java.util.List;

/**
 * 承运商月度绩效快照服务（《79》卡 F ②）。
 *
 * <p>base 侧只做两件事：整批覆盖写、分页读。指标怎么算由 web-manager 负责 ——
 * 承运商归属跨 work（任务准时）/oms（应付、理赔）/base（档案）三方数据，
 * 放在聚合层才不会让三个域互相依赖。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
public interface ICarrierKpiService extends IService<CarrierKpiMonth> {

    /**
     * 整批写入（同租户 + 月份 + 承运商覆盖，幂等）。
     *
     * @param rows       统计结果（statMonth、carrierId 必填）
     * @param operatorId 操作人（写审计字段，可空）
     * @return 实际写入条数
     * @throws IllegalArgumentException 必填项缺失
     */
    int batchSave(List<CarrierKpiDto> rows, Long operatorId);

    /**
     * 分页读快照。
     *
     * @param month     统计月份 yyyy-MM，空则查全部
     * @param carrierId 承运商 id，可空
     */
    IPage<CarrierKpiMonth> page(Integer page, Integer pageSize, String month, Long carrierId);

    /**
     * 月份汇总（页面顶部五格用，按整月全量算）。
     *
     * @param month 统计月份 yyyy-MM，空则取当前月
     * @return { month, carrierCount, taskCount, onTimeRate, exceptionCount, claimAmount, flaggedCount, collected }
     */
    java.util.Map<String, Object> summary(String month);
}
