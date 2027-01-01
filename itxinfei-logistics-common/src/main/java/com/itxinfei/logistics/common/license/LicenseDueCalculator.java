package com.itxinfei.logistics.common.license;

import com.itxinfei.logistics.common.enums.LicenseReminderLevel;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 证照剩余天数与预警档位计算（纯函数，无副作用）。
 *
 * <p>口径（《79》卡 A /《07》§11.9；2026-12-26 拍板 Q-X37：到期当日即过期）：
 * <ul>
 *   <li>剩余天数 {@code d ≤ 0}（含到期当日）→ {@link LicenseReminderLevel#EXPIRED}；</li>
 *   <li>{@code 0 < d ≤ t} → 命中阈值 t（升序阈值序列中满足条件的最小值）；</li>
 *   <li>{@code d} 大于所有阈值 → 返回 {@code -1}（本轮不提醒）。</li>
 * </ul>
 * 装配侧（T2 禁派）与扫描 Job（T1）共用本类，避免两处口径漂移。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
public final class LicenseDueCalculator {

    /** 不命中的返回值 */
    public static final int NO_REMINDER = -1;

    private LicenseDueCalculator() {
    }

    /**
     * 计算剩余天数。
     *
     * @param dueDate 到期日
     * @param today   基准日期（由调用方传入，便于测试注入，禁在内层直接 now()）
     * @return 剩余天数（可能为负）
     */
    public static long remainingDays(LocalDate dueDate, LocalDate today) {
        return ChronoUnit.DAYS.between(today, dueDate);
    }

    /**
     * 剩余天数 → 预警档位。
     *
     * @param remainingDays 剩余天数
     * @param thresholds    阈值集合（如 {@code [7,15,30]}）；内部复制并升序排序，传入顺序不敏感
     * @return 命中档位；{@code d≤0}（含到期当日，Q-X37）返回 {@link LicenseReminderLevel#EXPIRED}；不提醒返回 {@link #NO_REMINDER}
     */
    public static int levelOf(long remainingDays, List<Integer> thresholds) {
        if (remainingDays <= 0) {
            return LicenseReminderLevel.EXPIRED;
        }
        if (thresholds == null || thresholds.isEmpty()) {
            return NO_REMINDER;
        }
        List<Integer> sorted = new ArrayList<>(thresholds);
        Collections.sort(sorted);
        for (int t : sorted) {
            if (remainingDays <= t) {
                return t;
            }
        }
        return NO_REMINDER;
    }
}
