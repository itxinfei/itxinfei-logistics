package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 百度 Web 服务日配额监控与告警（《88》§SPEC-5.2，M1 配额保护）。
 *
 * <p>按日统计 {@code RouteClient} 累计的百度出网调用量，与动态配置
 * {@code baidu.map.daily-quota}（账号中心实查值，仓库不硬编码）比较；
 * 达 80%（可由 {@code baidu.map.quota.alert-percent} 调整）时：
 * ① 投递管理员站内信告警；② 写 Redis 闸 {@code baidu:api:quota-open} 打开降级，
 * 微服务/单体共享同一 Redis，无需进程内 CircuitBreakerRegistry。</p>
 *
 * <p>未配置配额分母时只记录不告警，避免把个人档配额误当系统口径（修《88》Q-M10）。</p>
 *
 * <p>租户口径：告警接收人（{@code baidu.map.quota.alert-user-id}）与其所属租户
 * （{@code baidu.map.quota.alert-tenant-id}，默认 1）都走动态配置；投递前显式绑定该租户，
 * 否则 {@code sys_notify_record.tenant_id} 落 0，接收人按自己租户查消息列表看不到本条告警
 * （audit_19 收口：2027-01-02 拍板「配置化租户」，只投一次，不做逐租户广播）。</p>
 */
@Slf4j
@Component
public class BaiduApiQuotaMonitorJob {

    /** 与 RouteClient.QUOTA_OPEN_KEY 同键（dispatch 不依赖 web-manager 实现，仅约定 Redis 契约） */
    public static final String QUOTA_OPEN_KEY = "baidu:api:quota-open";
    private static final String CONFIG_QUOTA = "baidu.map.daily-quota";
    private static final String CONFIG_ALERT_PERCENT = "baidu.map.quota.alert-percent";
    private static final String CONFIG_ALERT_USER = "baidu.map.quota.alert-user-id";
    /** 告警接收人所属租户：站内信落 sys_notify_record.tenant_id，取上下文；Job 线程无请求头会回落 0 */
    private static final String CONFIG_ALERT_TENANT = "baidu.map.quota.alert-tenant-id";

    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private DynamicConfigService dynamicConfig;
    @Autowired
    private NotifyFeign notifyFeign;

    @XxlJob("baiduApiQuotaMonitorJob")
    public void runJob() {
        if (!TenantJobSupport.canRun("baiduApiQuotaMonitorJob")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            long dailyQuota = dynamicConfig.getLong(CONFIG_QUOTA, 0L);
            if (dailyQuota <= 0) {
                String summary = "未配置 baidu.map.daily-quota，仅记录不告警";
                log.info("[百度配额监控] {}", summary);
                XxlJobHelper.handleSuccess(summary);
                return;
            }
            String date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            String countKey = "baidu:api:calls:" + date;
            String raw = redisTemplate.opsForValue().get(countKey);
            long used = raw == null ? 0L : Long.parseLong(raw);
            int alertPercent = dynamicConfig.getInt(CONFIG_ALERT_PERCENT, 80);
            double ratio = used * 100.0 / dailyQuota;
            String summary = "date=" + date + ", used=" + used + ", quota=" + dailyQuota
                    + ", usage=" + String.format("%.1f%%", ratio);
            if (ratio >= alertPercent) {
                openQuotaBreaker(used, dailyQuota, ratio, alertPercent);
            }
            log.info("[百度配额监控] {}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[百度配额监控] 任务异常", e);
            XxlJobHelper.handleFail("百度配额监控异常：" + e.getMessage());
        }
    }

    private void openQuotaBreaker(long used, long dailyQuota, double ratio, int alertPercent) {
        redisTemplate.opsForValue().set(QUOTA_OPEN_KEY, "1", Duration.ofHours(24));
        long receiverId = dynamicConfig.getLong(CONFIG_ALERT_USER, 1L);
        // 站内信租户取自 TenantContextHolder（Feign 头透传），Job 线程必须显式绑定接收人所属租户，
        // 否则记录落 tenant_id=0，接收人按自己租户查消息列表时看不到这条告警（audit_19 收口修复）。
        Long alertTenantId = dynamicConfig.getLong(CONFIG_ALERT_TENANT, 1L);
        String title = "百度地图 API 日配额告警";
        String content = "当日调用 " + used + " / " + dailyQuota + "（" + String.format("%.1f%%", ratio)
                + "），已达告警线 " + alertPercent + "%，已自动打开路线降级闸，请核查配额或优化缓存。";
        try {
            TenantContextHolder.setTenantId(alertTenantId);
            Boolean delivered = notifyFeign.push(1, receiverId, 1, "BAIDU_QUOTA", 0L,
                    "QUOTA_" + alertPercent, title, content, false);
            log.warn("[百度配额监控] 达 {}% 告警线，已打开降级闸，站内信投递={}（租户={}）",
                    alertPercent, delivered, alertTenantId);
        } catch (Exception e) {
            // 通知失败不影响降级闸生效
            log.error("[百度配额监控] 站内信投递失败（降级闸已打开）", e);
        } finally {
            TenantContextHolder.clear();
        }
    }
}
