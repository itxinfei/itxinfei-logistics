package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.EventOutboxEntity;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Component;

/**
 * 领域事件待发箱 Mapper（event_outbox，D13）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Component
@Mapper
public interface EventOutboxMapper extends BaseMapper<EventOutboxEntity> {
}