package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.PayReconcileDetail;
import org.apache.ibatis.annotations.Mapper;

/**
 * 渠道对账明细 Mapper（PAY-04，《138》）。
 *
 * <p>批量匹配更新走 {@code baseMapper.update(补丁实体, 条件 Wrapper)}，
 * 聚合与查询一律走 Wrapper（由多租户插件注入 tenant_id），不写自定义 SQL。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Mapper
public interface PayReconcileDetailMapper extends BaseMapper<PayReconcileDetail> {
}
