package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.SignConfirmRequestDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SignConfirmFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 签收补偿 Feign 熔断降级：返回业务错误而不是 null，
 * 让 BFF 明确拒绝本次妥投（不回写「已签收」的错误响应），避免半成功。
 */
@Slf4j
@Component
public class SignConfirmFeignFallback implements SignConfirmFeign {

    @Override
    public Result confirm(SignConfirmRequestDTO request) {
        log.warn("远程调用 itxinfei-logistics-work 失败: 签收补偿确认({})", request == null ? null : request.getSignNo());
        return Result.error(503, "签收补偿服务暂不可用，请稍后重试");
    }
}
