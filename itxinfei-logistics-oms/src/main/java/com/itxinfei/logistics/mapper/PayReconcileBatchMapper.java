package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.PayReconcileBatch;
import org.apache.ibatis.annotations.Mapper;

/**
 * 渠道对账批次 Mapper（PAY-04，《138》）。
 *
 * <p>聚合与查询一律走 Wrapper（由多租户插件注入 tenant_id），不写自定义 SQL，避免绕过租户过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Mapper
public interface PayReconcileBatchMapper extends BaseMapper<PayReconcileBatch> {
}
