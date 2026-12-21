package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.auth.service.internal.UserQueryService;
import com.itxinfei.logistics.auth.service.v1.NotifyService;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 网点爆仓预警（K1，《107》§SPEC-4.1）：扫描达到阈值的网点并推站内信给配置的监控角色。
 *
 * <p>由系统态定时任务经内部端点触发（无登录态、无租户上下文），本服务自行
 * 「扫全表 → 按租户分组 → 绑定租户 → 解析接收人 → 投递」。</p>
 *
 * <p>口径要点：</p>
 * <ul>
 *   <li>命中条件与只读接口 {@code /outlet/alert} 一致：容量&gt;0 且 使用率(向下取整) ≥ alert_threshold；</li>
 *   <li>接收人＝配置角色（{@code itxinfei-logistics.outlet.alert-role-ids}，默认运营调度员 2）下的启用账号，
 *       租户由网点自身 tenant_id 决定，投递前必须绑定 {@link TenantContextHolder}；</li>
 *   <li>幂等复用站内信既有唯一键（同租户/业务/节点/接收人只投一次）：同一网点只预警一次，
 *       本批不扩展"重复提醒/恢复后重报"；</li>
 *   <li>投递失败属非关键路径，不计异常抛出，计入统计由任务回执体现。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutletAlertService {

    /** 站内信业务类型标识（幂等键组成部分，禁与其他业务混用） */
    private static final String BIZ_TYPE = "outlet:stock-alert";

    /** 消息节点标识：同一网点同一节点只投一次 */
    private static final String NODE = "STOCK_ALERT";

    private final CoreOrgMapper orgMapper;
    private final UserQueryService userQueryService;
    private final NotifyService notifyService;

    /** 监控角色ID（逗号分隔），默认运营调度员 2；与《79》升级提醒的角色配置风格一致 */
    @Value("${itxinfei-logistics.outlet.alert-role-ids:2}")
    private String alertRoleIds;

    /** 单轮投递条数上限，防止异常数据把收件箱打爆 */
    @Value("${itxinfei-logistics.outlet.alert-max-push:500}")
    private int maxPush;

    /**
     * 扫描并推送本轮爆仓预警。
     *
     * @return 统计：{@code scanned} 命中网点数、{@code pushed} 实际新增条数、
     *         {@code duplicated} 幂等跳过数、{@code tenants} 涉及租户数
     */
    public Map<String, Object> scanAndPush() {
        List<Long> roleIds = parseRoleIds();
        if (roleIds.isEmpty()) {
            log.warn("[爆仓预警] 未配置监控角色(itxinfei-logistics.outlet.alert-role-ids)，本轮跳过");
            return stat(0, 0, 0, 0);
        }

        // 绕租户扫全表（任务线程无租户上下文），随后按网点自身租户分组处理
        List<CoreOrg> alerts = orgMapper.selectAlertList();
        if (alerts.isEmpty()) {
            log.info("[爆仓预警] 扫描完成：无命中网点");
            return stat(0, 0, 0, 0);
        }
        Map<Long, List<CoreOrg>> byTenant = alerts.stream()
                .filter(o -> o.getTenantId() != null)
                .collect(Collectors.groupingBy(CoreOrg::getTenantId));

        int pushed = 0;
        int duplicated = 0;
        for (Map.Entry<Long, List<CoreOrg>> entry : byTenant.entrySet()) {
            TenantContextHolder.setTenantId(entry.getKey());
            try {
                Set<Long> receivers = new LinkedHashSet<>();
                for (Long roleId : roleIds) {
                    receivers.addAll(userQueryService.idsByRole(roleId));
                }
                if (receivers.isEmpty()) {
                    log.warn("[爆仓预警] 租户[{}] 角色{} 下无启用账号，本轮不推送", entry.getKey(), roleIds);
                    continue;
                }
                for (CoreOrg org : entry.getValue()) {
                    if (pushed + duplicated >= maxPush) {
                        log.warn("[爆仓预警] 达到单轮上限 {}，剩余网点顺延下一轮", maxPush);
                        break;
                    }
                    int created = notifyService.pushBatch(receivers, NotifyService.TYPE_SYSTEM,
                            BIZ_TYPE, org.getId(), NODE, title(org), content(org), false);
                    if (created > 0) {
                        pushed += created;
                    } else {
                        duplicated++;
                    }
                }
            } finally {
                TenantContextHolder.clear();
            }
        }
        log.warn("[爆仓预警] 扫描完成：命中={}, 新增={}, 幂等跳过={}, 租户数={}",
                alerts.size(), pushed, duplicated, byTenant.size());
        return stat(alerts.size(), pushed, duplicated, byTenant.size());
    }

    private String title(CoreOrg org) {
        return "网点爆仓预警：" + org.getName();
    }

    private String content(CoreOrg org) {
        int usage = usagePercent(org.getCurrentStock(), org.getCapacity());
        return String.format("当前库存 %s / 容量 %s，使用率 %d%%，已达预警阈值 %s%%，请及时分流。",
                org.getCurrentStock(), org.getCapacity(), usage, org.getAlertThreshold());
    }

    /**
     * 使用率 = 当前数 / 容量 × 100 向下取整；容量为空或 0 时返回 0（与 OutletService 同口径）
     */
    private int usagePercent(Integer current, Integer capacity) {
        if (capacity == null || capacity == 0 || current == null) {
            return 0;
        }
        return (int) Math.floor((double) current * 100 / capacity);
    }

    private List<Long> parseRoleIds() {
        if (!StringUtils.hasText(alertRoleIds)) {
            return new ArrayList<>();
        }
        return Arrays.stream(alertRoleIds.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return Long.valueOf(s);
                    } catch (NumberFormatException e) {
                        log.warn("[爆仓预警] 非法角色ID已忽略: {}", s);
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private Map<String, Object> stat(int scanned, int pushed, int duplicated, int tenants) {
        Map<String, Object> m = new HashMap<>();
        m.put("scanned", scanned);
        m.put("pushed", pushed);
        m.put("duplicated", duplicated);
        m.put("tenants", tenants);
        return m;
    }
}
