package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

/**
 * OMS 订单内部端点 Feign（《110》§2.5 离线同步的核销落库通道）。
 *
 * <p>对接 itxinfei-logistics-oms 的 {@code /order/internal/**}（不经网关，入站受 Same-Token 保护，
 * 凭证由 common 的 {@code SameTokenRequestInterceptor} 出站注入）。选它而不是自己写订单表，
 * 是因为核销规则（状态机 9→10、取件码校验、库存 -1 outbox）全在 oms。</p>
 *
 * <p>包名必须是 {@code com.itxinfei.logistics.feign}：auth 启动类的
 * {@code @EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")} 只扫这个包。</p>
 */
@FeignClient(name = "itxinfei-logistics-oms", path = "/order/internal")
public interface OmsOrderInternalFeign {

    /**
     * 自提核销：订单 9→10 并留痕；幂等（已核销返回成功）。
     *
     * @param id      订单主键（明文数字串，oms 侧 {@code Long.valueOf} 解析）
     * @param body    {@code verifierId} 核销人（登录用户ID）、{@code pickupCode} 取件码
     */
    @PutMapping("/{id}/pickup/verify")
    Result pickupVerify(@PathVariable("id") String id, @RequestBody Map<String, String> body);
}
