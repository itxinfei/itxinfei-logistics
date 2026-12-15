package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ClaimEscalationFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 理赔超期扫描 Feign 熔断降级
 *
 * <p>后台任务触发：降级返回失败结果，让 XXL 任务按「执行失败」记录并在控制台报警，
 * 而不是伪装成功后无人知道今天的超期提醒没发出去。</p>
 */
@Slf4j
@Component
public class ClaimEscalationFeignFallback implements ClaimEscalationFeign {

    @Override
    public Result escalate() {
        log.error("远程调用 itxinfei-logistics-oms 失败: claim/internal/escalate——理赔超期提醒未发送");
        return Result.error("服务降级，理赔超期扫描未执行");
    }
}
