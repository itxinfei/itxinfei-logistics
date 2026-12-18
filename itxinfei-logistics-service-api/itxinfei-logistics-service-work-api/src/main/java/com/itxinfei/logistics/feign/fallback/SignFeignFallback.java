package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.SignApplyDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.SignFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 妥投编排 Feign 熔断降级（C2 / SIG-006）。
 *
 * <p>降级返回失败码，由 BFF 原样回给前端：调用方不会把「服务不可用」误判成签收成功。</p>
 */
@Slf4j
@Component
public class SignFeignFallback implements SignFeign {

    @Override
    public Result apply(SignApplyDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: sign apply(requestNo={}), 返回error", dto == null ? null : dto.getRequestNo());
        return Result.error(500, "签收编排服务不可用，请稍后重试");
    }
}
