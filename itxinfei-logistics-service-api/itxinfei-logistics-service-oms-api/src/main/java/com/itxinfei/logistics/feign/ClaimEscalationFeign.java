package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ClaimEscalationFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 理赔超期扫描内部 Feign（《79》卡 B ②）
 *
 * <p>触发方：itxinfei-logistics-dispatch 的 XXL-Job 处理器
 * {@code claimOverdueEscalationTask}（执行器 appname=xinfei-dispatch）。
 * 业务实现与收件人口径在 itxinfei-logistics-oms 侧，本接口只是触发通道。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = ClaimEscalationFeignFallback.class,
        path = "/claim/internal")
public interface ClaimEscalationFeign {

    /**
     * 执行一次超期扫描 + 升级提醒（同一天重复调用幂等）
     *
     * @return data 为统计：overdue/pushed/duplicated/skipped/truncated
     */
    @PostMapping("/escalate")
    Result escalate();
}
