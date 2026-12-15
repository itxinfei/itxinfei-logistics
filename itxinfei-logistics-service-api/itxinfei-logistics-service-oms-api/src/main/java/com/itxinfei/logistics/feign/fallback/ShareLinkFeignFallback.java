package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ShareLinkFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 运单分享链接 Feign 熔断降级（《79》卡 H-5）
 *
 * <p>降级一律返回失败：分享链接属于"生成了就必须可用"的动作，
 * 静默成功会让人把死链接发出去。</p>
 */
@Slf4j
@Component
public class ShareLinkFeignFallback implements ShareLinkFeign {

    @Override
    public Result create(Long orderId, Integer expireHours, Integer maxViews, Long operatorId) {
        log.error("远程调用 itxinfei-logistics-oms 失败: /share/link（orderId={}）", orderId);
        return Result.error("服务降级，分享链接未生成");
    }

    @Override
    public Result list(Long orderId) {
        log.error("远程调用 itxinfei-logistics-oms 失败: /share/link/list（orderId={}）", orderId);
        return Result.error("服务降级，分享链接列表不可用");
    }

    @Override
    public Result revoke(Long id) {
        log.error("远程调用 itxinfei-logistics-oms 失败: /share/link/{}/revoke", id);
        return Result.error("服务降级，分享链接未撤销");
    }
}
