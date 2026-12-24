package com.itxinfei.logistics.tenant;

import com.itxinfei.logistics.feign.OrgFeign;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 系统态租户解析器：Quartz 定时任务没有登录态与请求头，执行前按机构ID反查其租户ID。
 *
 * <p>机构归属变更频率极低，结果以 {@link ConcurrentHashMap} 做进程内缓存（带 TTL），避免引入额外缓存中间件；
 * 远程失败的结果<b>不</b>缓存，下一轮可重新解析（避免把一次抖动固化成长期租户 0）。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrgTenantResolver {

    /**
     * 缓存有效期（分钟）：到期后重新解析，避免机构换租户/机构迁移后一直读到旧值（R-dispatch-0014）
     */
    private static final long CACHE_TTL_MINUTES = 10L;

    private final OrgFeign orgFeign;

    private final Map<Long, CacheEntry> tenantCache = new ConcurrentHashMap<>();

    /**
     * 缓存条目：租户ID + 过期时间戳
     */
    private static final class CacheEntry {
        private final Long tenantId;
        private final long expireAt;

        private CacheEntry(Long tenantId, long expireAt) {
            this.tenantId = tenantId;
            this.expireAt = expireAt;
        }
    }

    /**
     * 按机构ID解析租户ID。
     *
     * @param orgId 机构ID
     * @return 租户ID；机构ID为空、远程失败或查无数据时返回 0（与 itxinfei-logistics-auth 安全回落一致，不泄露租户数据）
     */
    public Long resolve(Long orgId) {
        if (orgId == null) {
            return 0L;
        }
        long now = System.currentTimeMillis();
        CacheEntry cached = tenantCache.get(orgId);
        if (cached != null && cached.expireAt > now) {
            return cached.tenantId;
        }
        try {
            Long tenantId = orgFeign.getTenantIdByOrgId(orgId);
            if (tenantId != null) {
                tenantCache.put(orgId, new CacheEntry(tenantId,
                        now + CACHE_TTL_MINUTES * 60_000L));
                log.info("系统态机构[{}]解析出租户[{}]", orgId, tenantId);
                return tenantId;
            }
            // 查无数据：清掉可能已过期的旧条目，避免后续永远读到陈旧值
            tenantCache.remove(orgId);
        } catch (Exception e) {
            log.error("系统态机构[{}]解析租户失败，本轮回落租户0", orgId, e);
        }
        return 0L;
    }
}
