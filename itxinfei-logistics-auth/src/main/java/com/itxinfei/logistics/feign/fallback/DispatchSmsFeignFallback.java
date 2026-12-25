package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.feign.DispatchSmsFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 短信发送 Feign 熔断降级（{@link DispatchSmsFeign} 的 fallback 实现）。
 *
 * <p><b>当前未生效</b>（A-004 / R-auth-feign-001，2026-12-25 拍板）：auth 未引入 circuitbreaker starter，
 * {@code spring.cloud.openfeign.circuitbreaker.enabled=false}，此类不会被 Feign 调用。
 * 短信发送失败的实际兜底在 {@code UserService#sendSmsCode} 的 try/catch：
 * 通道故障时把固定码写回同一 Redis 键，保证「发的码」与「校验的码」一致，登录流程不阻断。</p>
 */
@Slf4j
@Component
public class DispatchSmsFeignFallback implements DispatchSmsFeign {

    @Override
    public Result send(String mobile, String content) {
        log.warn("远程调用 itxinfei-logistics-dispatch 失败: send(mobile={})", SensitiveMasker.maskMobile(mobile));
        return Result.error("服务降级，短信发送失败");
    }
}
