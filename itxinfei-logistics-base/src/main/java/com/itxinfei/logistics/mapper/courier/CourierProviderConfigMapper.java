package com.itxinfei.logistics.mapper.courier;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.courier.CourierProviderConfig;
import org.apache.ibatis.annotations.Mapper;

/**
 * 多快递渠道配置 Mapper（111 §SPEC-2.2）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Mapper
public interface CourierProviderConfigMapper extends BaseMapper<CourierProviderConfig> {
}
