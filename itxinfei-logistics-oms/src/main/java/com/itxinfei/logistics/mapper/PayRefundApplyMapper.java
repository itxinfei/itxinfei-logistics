package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.PayRefundApply;
import org.apache.ibatis.annotations.Mapper;

/**
 * 退款申请单 Mapper（PAY-03，《137》）。
 *
 * <p>已登记退款合计等聚合一律走 Wrapper（由多租户插件注入 tenant_id），
 * 不写自定义 SQL，避免绕过租户过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Mapper
public interface PayRefundApplyMapper extends BaseMapper<PayRefundApply> {
}
