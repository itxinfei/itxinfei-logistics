package com.itxinfei.logistics.common.context;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
     * 解析任务参数里的 {@code tenantIds}（多租户系统任务的唯一租户口径）。
     *
     * <p>写法：{@code tenantIds=1,2}，容忍逗号后空白；非法片段（字母、0、负数）忽略；
     * 结果去重且保持出现顺序。返回空列表＝没写或全是非法值，调用方必须据此
     * {@code handleFail}，不得回落租户 0 执行——否则 {@code TenantLineInnerInterceptor}
     * 会把 SQL 拼成 {@code tenant_id = 0}，任务恒扫 0 行还报成功（静默空转）。</p>
     *
     * <p>收口在此处的原因：改派宽限（reassignGraceScanTask）、异常调度单重试、月结、到件提醒
     * 等多个 Job 都要同一套解析口径，各自复制一份必然走样。</p>
     *
     * @param jobParam XXL-Job 任务参数原文，可为 null
     * @return 租户数组（&gt;0、去重、保序）；缺参或全非法时为空列表
     */
    public static List<Long> parseTenantIds(String jobParam) {
        Set<Long> result = new LinkedHashSet<>();
        if (jobParam == null || jobParam.isBlank()) {
            return new ArrayList<>();
        }
        Matcher matcher = TENANT_IDS_PATTERN.matcher(jobParam);
        while (matcher.find()) {
            for (String part : matcher.group(1).split(",")) {
                String trimmed = part.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    long value = Long.parseLong(trimmed);
                    if (value > 0) {
                        result.add(value);
                    }
                } catch (NumberFormatException ignored) {
                    // 非法片段（如 tenantIds=1,x）只忽略该片段，不否定整条参数
                }
            }
        }
        return new ArrayList<>(result);
    }

    /** 与历史各 Job 同款：容忍逗号后空白，允许多次出现（循环累加）。 */
    private static final Pattern TENANT_IDS_PATTERN =
            Pattern.compile("tenantIds\\s*=\\s*([0-9,\\s\\-]+)", Pattern.CASE_INSENSITIVE);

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
