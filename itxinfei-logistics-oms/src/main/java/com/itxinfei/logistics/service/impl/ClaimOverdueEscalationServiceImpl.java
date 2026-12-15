package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.mapper.OmsExceptionClaimMapper;
import com.itxinfei.logistics.service.IClaimOverdueEscalationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 理赔超期升级提醒实现（《79》卡 B ②）
 *
 * <p>三个设计取舍，写清楚免得后人改坏：</p>
 * <ol>
 *   <li><b>扫描跨租户、投递按租户</b>：后台线程没有登录态，多租户插件会回落 tenant_id=0，
 *       所以查询走 {@code @InterceptorIgnore} 的专用 SQL；但发站内信、查角色用户必须先
 *       {@link TenantContextHolder#setTenantId} 绑定该条记录的租户，否则会推到错的租户或推不出去。</li>
 *   <li><b>当天不重复发</b>：站内信自身的幂等键是「租户+业务类型+业务主键+节点+接收人」，
 *       节点里带上日期（{@code OVERDUE_2026-12-15}），同一天多次扫描天然去重，
 *       跨天则各发一条——这正是「每日升级提醒」想要的语义，不需要额外加字段。</li>
 *   <li><b>单次投递上限</b>：{@code escalation-max-push} 默认 500，防止一次性几千条把
 *       站内信与 Feign 链路打爆；超出部分记 truncated 并 WARN，第二天继续，不会漏人。</li>
 * </ol>
 */
@Slf4j
@Service
public class ClaimOverdueEscalationServiceImpl implements IClaimOverdueEscalationService {

    /** 站内信业务类型（报告与检索锚点，改这里要同步运维口径） */
    private static final String BIZ_TYPE = "EXCEPTION_CLAIM";

    /** 站内信类型：系统通知（auth NotifyService.TYPE_SYSTEM=3） */
    private static final int NOTIFY_TYPE_SYSTEM = 3;

    /** 收件人类型：后台用户（auth NotifyService.RT_USER=1） */
    private static final int RT_USER = 1;

    /**
     * 升级提醒同时发给哪些角色（逗号分隔，默认 7=FINANCE）。
     * 外部化是因为「谁来兜超期单」是管理口径，不该写死在代码里。
     */
    @Value("${itxinfei-logistics.exception-claim.escalation-role-ids:7}")
    private String escalationRoleIds;

    /** 单次扫描最多投递条数，防止一次性打爆站内信 */
    @Value("${itxinfei-logistics.exception-claim.escalation-max-push:500}")
    private int maxPush;

    @Autowired
    private OmsExceptionClaimMapper claimMapper;

    @Autowired
    private NotifyFeign notifyFeign;

    @Autowired
    private UserFeign userFeign;

    @Override
    public Map<String, Object> scanAndEscalate() {
        LocalDateTime now = LocalDateTime.now();
        List<OmsExceptionClaim> overdue = claimMapper.selectOverdueForScan(now);
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("overdue", overdue == null ? 0 : overdue.size());
        if (overdue == null || overdue.isEmpty()) {
            stat.put("pushed", 0);
            stat.put("duplicated", 0);
            stat.put("skipped", 0);
            stat.put("truncated", 0);
            return stat;
        }

        List<Long> roleIds = parseRoleIds();
        // 租户 → 角色用户缓存：同一租户一次扫描可能要处理几十张单，不能每单都跨服务查一次
        Map<Long, Set<Long>> roleUserCache = new HashMap<>();
        String node = "OVERDUE_" + LocalDate.now();

        int pushed = 0;
        int duplicated = 0;
        int skipped = 0;
        int truncated = 0;

        for (OmsExceptionClaim claim : overdue) {
            if (claim.getTenantId() == null) {
                // 租户为空的老数据：不确定归属就不能发，避免跨租户泄露
                log.warn("[理赔超期] 理赔单[{}]缺 tenantId，跳过升级提醒", claim.getId());
                skipped++;
                continue;
            }
            long overdueDays = claim.getDeadline() == null
                    ? 0
                    : Math.max(0, Duration.between(claim.getDeadline(), now).toDays());
            try {
                TenantContextHolder.setTenantId(claim.getTenantId());
                Set<Long> receivers = resolveReceivers(claim, roleIds, roleUserCache);
                if (receivers.isEmpty()) {
                    log.warn("[理赔超期] 理赔单[{}]无可用收件人（登记人缺失且角色[{}]下无启用账号）",
                            claim.getId(), roleIds);
                    skipped++;
                    continue;
                }
                String title = "理赔单超期未结（已超 " + overdueDays + " 天）";
                String content = buildContent(claim, overdueDays);
                for (Long receiver : receivers) {
                    if (pushed >= maxPush) {
                        truncated++;
                        continue;
                    }
                    Boolean created = notifyFeign.push(RT_USER, receiver, NOTIFY_TYPE_SYSTEM,
                            BIZ_TYPE, claim.getId(), node, title, content, false);
                    if (Boolean.TRUE.equals(created)) {
                        pushed++;
                    } else {
                        // false = 当天已投过（幂等命中）或投递失败，均无需报错
                        duplicated++;
                    }
                }
            } catch (Exception e) {
                log.error("[理赔超期] 理赔单[{}]升级提醒失败（不影响其他单）", claim.getId(), e);
                skipped++;
            } finally {
                TenantContextHolder.clear();
            }
        }

        stat.put("pushed", pushed);
        stat.put("duplicated", duplicated);
        stat.put("skipped", skipped);
        stat.put("truncated", truncated);
        log.warn("[理赔超期] 扫描完成：超期{}，投递{}，幂等命中{}，跳过{}，截断{}",
                stat.get("overdue"), pushed, duplicated, skipped, truncated);
        return stat;
    }

    /**
     * 收件人 = 登记人 + 升级角色下的启用账号（去重、去空）
     */
    private Set<Long> resolveReceivers(OmsExceptionClaim claim, List<Long> roleIds,
                                       Map<Long, Set<Long>> roleUserCache) {
        Set<Long> receivers = new LinkedHashSet<>();
        if (claim.getRegisterBy() != null) {
            receivers.add(claim.getRegisterBy());
        }
        Set<Long> roleUsers = roleUserCache.computeIfAbsent(claim.getTenantId(), tenantId -> {
            Set<Long> ids = new LinkedHashSet<>();
            for (Long roleId : roleIds) {
                try {
                    List<Long> userIds = userFeign.idsByRole(roleId);
                    if (userIds != null) {
                        ids.addAll(userIds);
                    }
                } catch (Exception e) {
                    log.warn("[理赔超期] 租户[{}]查角色[{}]账号失败，本次跳过该角色", tenantId, roleId, e);
                }
            }
            return ids;
        });
        receivers.addAll(roleUsers);
        return receivers;
    }

    private String buildContent(OmsExceptionClaim claim, long overdueDays) {
        List<String> parts = new ArrayList<>();
        parts.add("理赔单ID " + claim.getId());
        if (claim.getOrderId() != null) {
            parts.add("订单ID " + claim.getOrderId());
        }
        if (StringUtils.isNotBlank(claim.getExceptionType())) {
            parts.add("异常类型 " + claim.getExceptionType());
        }
        if (claim.getDeadline() != null) {
            parts.add("结案时限 " + claim.getDeadline().toLocalDate());
        }
        parts.add("已超期 " + overdueDays + " 天");
        return String.join("，", parts) + "。请尽快定责结案，避免赔付失控。";
    }

    /**
     * 解析升级角色配置（逗号分隔），容错空值与非法项
     */
    private List<Long> parseRoleIds() {
        List<Long> roleIds = new ArrayList<>();
        if (StringUtils.isBlank(escalationRoleIds)) {
            return roleIds;
        }
        for (String raw : escalationRoleIds.split(",")) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                roleIds.add(Long.valueOf(trimmed));
            } catch (NumberFormatException e) {
                log.warn("[理赔超期] 非法角色配置已忽略: {}", trimmed);
            }
        }
        return roleIds;
    }
}
