package com.itxinfei.logistics.service.courier;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.entity.courier.CourierProviderConfig;
import com.itxinfei.logistics.mapper.courier.CourierProviderConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 渠道用量计量（111《111》§SPEC-2.3）：真正调过一次渠道就 +1，配额扫描才有数可看。
 *
 * <p>只对 {@code monthly_quota > 0} 的渠道计数（0=不限，计了也没意义，还会白写一次 update）。
 * 计费口径按"调用次数"，不看调用成败——渠道返回失败也占用了对方的请求额度，
 * 这一单不计，配额就会少算、晚停。</p>
 *
 * <p>计量失败**不抛异常**：面单主链路不能因为计量写库失败而回滚/失败，只记 warn。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourierUsageService {

    private final CourierProviderConfigMapper providerMapper;

    /**
     * 渠道用量 +1（按 code 与当前租户）。
     *
     * <p>租户条件交给多租户拦截器，这里不手写 tenant_id，避免与拦截器重复拼接。</p>
     */
    public void recordUsage(String code) {
        if (code == null || code.isBlank()) {
            return;
        }
        try {
            int updated = providerMapper.update(null, new LambdaUpdateWrapper<CourierProviderConfig>()
                    .eq(CourierProviderConfig::getCode, code)
                    .gt(CourierProviderConfig::getMonthlyQuota, 0)
                    .setSql("used_quota = used_quota + 1")
                    .set(CourierProviderConfig::getUpdatedAt, java.time.LocalDateTime.now()));
            if (updated == 0) {
                log.debug("[快递渠道配额] 渠道 {} 未计量（不存在或不限量）", code);
            }
        } catch (Exception e) {
            log.warn("[快递渠道配额] 渠道 {} 用量计量失败，不影响面单生成: {}", code, e.getMessage());
        }
    }
}
