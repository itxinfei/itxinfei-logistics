package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.RoutePlanVersionHistoryEntity;

import java.util.List;

/**
 * 路线版本历史服务（M3《113》§SPEC-3.3）
 *
 * <p>重算生效时落一条历史，供调度端按排线查询「路线变更记录」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public interface IRoutePlanVersionHistoryService extends IService<RoutePlanVersionHistoryEntity> {

    /**
     * 写一条版本历史
     *
     * @param history 历史记录（routePlanId/版本/新旧线路必填）
     * @return true=写入成功
     */
    boolean record(RoutePlanVersionHistoryEntity history);

    /**
     * 按排线查历史（按版本号倒序，即最近变更在前）
     *
     * @param routePlanId 排线id
     * @return 历史列表；无记录返回空列表
     */
    List<RoutePlanVersionHistoryEntity> listByPlan(Long routePlanId);
}
