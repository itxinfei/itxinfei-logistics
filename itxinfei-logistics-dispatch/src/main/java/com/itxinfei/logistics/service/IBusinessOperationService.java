package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.OrderLineTripsTruckDriverDTO;

import java.util.List;

/**
 * 调度落库编排服务（C8《77》§8.8-4）
 *
 * <p>原「先建无资源运输任务再找车」的两段式流程已废弃：现在由配载引擎产出可行分配项后，
 * 再调用 WORK 本地事务 confirm 一次性落库。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface IBusinessOperationService {

    /**
     * 对配载可行分配项调用 WORK confirm 落库，并回写 OMS/运输任务。
     *
     * <p>单条分配失败仅登记异常单转人工，不中断其余线路/分配项；
     * OMS 回写失败时补偿取消方案并复位运单调度标记。</p>
     *
     * @param assignments 配载分配项（每条对应一辆车/一个任务）
     * @param orgId       当前机构ID（异常单登记用）
     */
    void confirmLoadPlans(List<OrderLineTripsTruckDriverDTO> assignments, Long orgId);
}
