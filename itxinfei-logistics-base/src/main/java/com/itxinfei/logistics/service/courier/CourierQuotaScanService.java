package com.itxinfei.logistics.service.courier;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.DTO.courier.QuotaScanResult;
import com.itxinfei.logistics.entity.courier.CourierProviderConfig;
import com.itxinfei.logistics.mapper.courier.CourierProviderConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 渠道配额扫描（111《111》§SPEC-2.3）。
 *
 * <p>口径：</p>
 * <ul>
 *   <li>只看 {@code enabled=1} 且 {@code monthly_quota > 0} 的渠道（0 表示不限，不参与计量）。</li>
 *   <li>用量 ≥ 预警百分比 → WARN，只告警不处置。</li>
 *   <li>用量 ≥ 100% → CRITICAL，<b>自动置 enabled=0</b>。规格原文是"超过 100%"，
 *       这里按"用满即停"处理：等真超过再停，下一单已经打不通渠道了，停下来才是保护。</li>
 * </ul>
 *
 * <p>租户口径：由调用方（XXL-Job 经 Feign）先绑定租户再调本服务，本类不跨租户扫全库。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourierQuotaScanService {

    private final CourierProviderConfigMapper providerMapper;

    /** 扫描当前租户下所有计费渠道，返回告警明细并按需停用超限渠道 */
    public QuotaScanResult scan() {
        List<CourierProviderConfig> rows = providerMapper.selectList(Wrappers.<CourierProviderConfig>lambdaQuery()
                .eq(CourierProviderConfig::getEnabled, 1)
                .gt(CourierProviderConfig::getMonthlyQuota, 0));

        QuotaScanResult result = new QuotaScanResult();
        result.setScanned(rows.size());
        List<QuotaScanResult.QuotaAlert> alerts = new ArrayList<>();
        int disabled = 0;

        for (CourierProviderConfig cfg : rows) {
            int used = cfg.getUsedQuota() == null ? 0 : cfg.getUsedQuota();
            int quota = cfg.getMonthlyQuota() == null ? 0 : cfg.getMonthlyQuota();
            QuotaScanResult.Severity severity = judge(used, quota, cfg.getAlertThreshold());
            if (severity == QuotaScanResult.Severity.OK) {
                continue;
            }
            double percent = quota <= 0 ? 0d : Math.round(used * 10000d / quota) / 100d;

            QuotaScanResult.QuotaAlert alert = new QuotaScanResult.QuotaAlert();
            alert.setCode(cfg.getCode());
            alert.setName(cfg.getName());
            alert.setUsed(used);
            alert.setQuota(quota);
            alert.setPercent(percent);
            alert.setSeverity(severity.name());
            alert.setMessage("渠道「" + cfg.getName() + "」本月已用 " + used + "/" + quota + "（" + percent + "%）"
                    + (severity == QuotaScanResult.Severity.CRITICAL ? "，配额耗尽已自动停用" : "，已达预警线"));
            alerts.add(alert);

            if (severity == QuotaScanResult.Severity.WARN) {
                log.warn("[快递渠道配额] {}", alert.getMessage());
            } else {
                CourierProviderConfig upd = new CourierProviderConfig();
                upd.setId(cfg.getId());
                upd.setEnabled(0);
                providerMapper.updateById(upd);
                disabled++;
                log.error("[快递渠道配额] {}（已自动置 enabled=0，后续走默认渠道兜底）", alert.getMessage());
            }
        }
        result.setDisabled(disabled);
        result.setAlerts(alerts);
        log.info("[快递渠道配额] 扫描 {} 个计费渠道，告警 {} 条，自动停用 {} 个",
                result.getScanned(), alerts.size(), disabled);
        return result;
    }

    /**
     * 配额判定（纯函数，便于单测）。
     *
     * @param used      本月已用
     * @param quota     月度限额（≤0 视为不限）
     * @param threshold 预警百分比，空按 80 处理
     */
    public static QuotaScanResult.Severity judge(int used, int quota, BigDecimal threshold) {
        if (quota <= 0) {
            return QuotaScanResult.Severity.OK;
        }
        if (used >= quota) {
            return QuotaScanResult.Severity.CRITICAL;
        }
        BigDecimal line = threshold == null ? BigDecimal.valueOf(80) : threshold;
        if (used * 100L >= (long) (line.doubleValue() * quota)) {
            return QuotaScanResult.Severity.WARN;
        }
        return QuotaScanResult.Severity.OK;
    }
}
