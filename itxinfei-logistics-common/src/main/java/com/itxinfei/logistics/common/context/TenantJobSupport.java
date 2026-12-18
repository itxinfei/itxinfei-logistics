package com.itxinfei.logistics.common.context;

import lombok.extern.slf4j.Slf4j;

/**
 * 系统任务（XXL-Job / MQ / @Scheduled）的租户前置判定（C4 Step 3）。
 *
 * <p>定时任务没有 HTTP 请求头，租户只能来自线程上下文——通常由「按租户遍历」或事件体携带。
 * 在按租户遍历改造完成前，这里先立一条明确口径：</p>
 * <ul>
 *   <li>非严格模式（默认）：照旧执行，行为与历史一致，不阻断灰度；</li>
 *   <li>严格模式：拿不到租户就<b>跳过并告警</b>，绝不带着租户 0 去扫全库、写全库。</li>
 * </ul>
 *
 * <p>跳过不是静默吞掉：日志里带 JobHandler 名，配合 XXL-Job 控制台的执行失败告警可见。
 * 后续把任务改为 {@code sys_tenant} 遍历后，此判定自然不再触发。</p>
 */
@Slf4j
public final class TenantJobSupport {

    private TenantJobSupport() {
    }

    /**
     * 判断当前系统任务能否执行。
     *
     * @param jobName JobHandler 名（仅用于日志定位）
     * @return true=继续执行；false=严格模式且无租户上下文，调用方应跳过本轮
     */
    public static boolean canRun(String jobName) {
        if (TenantResolver.hasTenantContext()) {
            return true;
        }
        if (!TenantResolver.isStrict()) {
            return true;
        }
        log.warn("[系统任务][{}] 无租户上下文，严格模式下跳过本轮（避免跨租户扫描/写入）", jobName);
        return false;
    }
}
