package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CustomerCreditLimitFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 客户授信额度 Feign 熔断降级。
 *
 * <p>降级返回空 data（不是错误码）：调度侧对「取不到额度」按未配置额度处理（不限额），
 * 避免 oms 抖动把全部月结单卡死在闸门外——额度校验是风险提示，不应阻断主流程。</p>
 */
@Slf4j
@Component
public class CustomerCreditLimitFeignFallback implements CustomerCreditLimitFeign {

    @Override
    public Result summarize(String clientIds) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: summarize(clientIds={})", clientIds);
        return Result.ok().put("data", java.util.List.of());
    }
}
