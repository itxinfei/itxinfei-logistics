package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.mq.EventPublishCmd;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 领域事件发布 Feign 客户端（指向 itxinfei-logistics-dispatch，D13 outbox）。
 *
 * <p>BFF 无数据源，不能自建待发箱；统一经此内部端点交由 itxinfei-logistics-dispatch
 * 「先落箱再投递」，投递可靠性由 outbox 补偿保证。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@FeignClient(name = "${xinfei.feign.dispatch:itxinfei-logistics-dispatch}", path = "/internal/event")
public interface CustomerDispatchEventFeign {

    /**
     * 发布领域事件（服务端先落待发箱再立即投递；返回 code=0 即已接收）
     */
    @PostMapping("/publish")
    Result publish(@RequestBody EventPublishCmd cmd);
}