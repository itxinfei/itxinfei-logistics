package com.itxinfei.logistics.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.DTO.OutletStockChangeItemDTO;
import com.itxinfei.logistics.DTO.OutletSummaryVO;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.OutletAlertVO;
import com.itxinfei.logistics.auth.dto.OutletCapacityVO;
import com.itxinfei.logistics.auth.dto.OutletNearbyVO;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.auth.service.internal.OrgQueryService;
import com.itxinfei.logistics.common.context.RequestContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 村级三级网点（K1，《107》）：树/下级/容量/爆仓预警/附近网点查询。
 *
 * <p>数据载体是 {@code sys_org}（组织表），不是岗位表 sys_station。可见范围复用 FEAT-022 的
 * {@link OrgQueryService#scopeOrgIds(Long)}（主机构 + 全部下级）；范围为空或无法判定时不加机构条件
 * （与 {@code OrgScopeInnerInterceptor} 的 fail-open 约定一致），租户隔离仍由插件兜底。</p>
 *
 * <p>读接口不设权限码（对齐 OrgController 纪律，登录即可读）；三级角色的差异可见性由可见机构集合天然表达：
 * 县级用户主机构在县、镇级在镇、村级在村，各自只看得到本分支。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutletService {

    /** 附近网点默认半径（km）；层级默认值（县15/镇8/村5）属《91》范畴，这里只做兜底。 */
    private static final BigDecimal DEFAULT_RADIUS_KM = new BigDecimal("5");

    private static final int NEARBY_LIMIT = 20;

    /** 库存事件幂等键前缀（OMS 待发箱重投去重）；TTL 24h，覆盖补偿任务最长退避窗口。 */
    private static final String STOCK_EVENT_KEY = "outlet:stock:evt:";
    private static final Duration STOCK_EVENT_TTL = Duration.ofHours(24);

    /** 批量库存变更单批上限：一次 HTTP 最多带 500 条事件，超限直接拒绝（不静默截断）。 */
    private static final int STOCK_BATCH_MAX = 500;

    private final CoreOrgMapper orgMapper;
    private final OrgQueryService orgQueryService;
    private final OrgService orgService;
    private final StringRedisTemplate redis;

    /**
     * 当前登录用户的可见机构ID；null＝不过滤（未登录的系统态调用，或范围确实为空时的 fail-open）。
     */
    private List<Long> visibleOrgIds() {
        String raw = RequestContext.getUserId();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        long userId;
        try {
            userId = Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
        List<Long> ids = orgQueryService.scopeOrgIds(userId);
        if (ids.isEmpty()) {
            log.warn("[网点] 用户 {} 无可见机构范围，本次不按机构过滤（fail-open，租户隔离仍生效）", userId);
            return null;
        }
        return ids;
    }

    /**
     * 可见范围内的网点树。parentId 为空表示从根开始；传 parentId 时以该节点为根（无可见权限则返回空）。
     */
    public List<CoreOrg> tree(Long parentId) {
        List<CoreOrg> all = listVisible(null, visibleOrgIds(), null, null);
        Map<Long, List<CoreOrg>> byParent = all.stream()
                .collect(Collectors.groupingBy(o -> o.getParentId() == null ? 0L : o.getParentId()));
        Long rootId = parentId == null ? 0L : parentId;
        List<CoreOrg> roots = byParent.getOrDefault(rootId, List.of());
        roots.forEach(o -> o.setChildren(childrenOf(o.getId(), byParent)));
        return roots;
    }

    /**
     * 某网点的直属下级
     */
    public List<CoreOrg> children(Long id) {
        requireVisible(id);
        return listVisible(null, visibleOrgIds(), null, id);
    }

    /**
     * 某县（dict_area.id）下的完整网点树
     */
    public List<CoreOrg> countyTree(Long countyId) {
        List<CoreOrg> all = listVisible(null, visibleOrgIds(), countyId, null);
        Map<Long, List<CoreOrg>> byParent = all.stream()
                .collect(Collectors.groupingBy(o -> o.getParentId() == null ? 0L : o.getParentId()));
        return byParent.getOrDefault(0L, List.of()).stream()
                .peek(o -> o.setChildren(childrenOf(o.getId(), byParent)))
                .collect(Collectors.toList());
    }

    /**
     * 网点容量与预警状态
     */
    public OutletCapacityVO capacity(Long id) {
        CoreOrg org = requireVisible(id);
        OutletCapacityVO vo = new OutletCapacityVO();
        vo.setId(org.getId());
        vo.setName(org.getName());
        vo.setLevel(org.getLevel());
        vo.setBizMode(org.getBizMode());
        vo.setCapacity(org.getCapacity());
        vo.setCurrentStock(org.getCurrentStock());
        vo.setAlertThreshold(org.getAlertThreshold());
        vo.setUsagePercent(usagePercent(org.getCurrentStock(), org.getCapacity()));
        vo.setAlerted(vo.getUsagePercent() != null
                && vo.getAlertThreshold() != null
                && vo.getUsagePercent() >= vo.getAlertThreshold());
        return vo;
    }

    /**
     * 爆仓预警列表：可见范围内、容量>0 且使用率达到阈值的网点
     */
    public List<OutletAlertVO> alert() {
        List<CoreOrg> all = listVisible(null, visibleOrgIds(), null, null);
        return all.stream()
                .filter(o -> o.getCapacity() != null && o.getCapacity() > 0)
                .map(o -> {
                    int usage = usagePercent(o.getCurrentStock(), o.getCapacity());
                    OutletAlertVO vo = new OutletAlertVO();
                    vo.setId(o.getId());
                    vo.setName(o.getName());
                    vo.setLevel(o.getLevel());
                    vo.setCountyId(o.getCountyId() == null ? null : o.getCountyId().longValue());
                    vo.setCapacity(o.getCapacity());
                    vo.setCurrentStock(o.getCurrentStock());
                    vo.setAlertThreshold(o.getAlertThreshold());
                    vo.setUsagePercent(usage);
                    return vo;
                })
                .filter(vo -> vo.getAlertThreshold() != null && vo.getUsagePercent() >= vo.getAlertThreshold())
                .collect(Collectors.toList());
    }

    /**
     * 附近网点：按距离升序；半径缺省 5km，最多 20 条
     */
    public List<OutletNearbyVO> nearby(BigDecimal latitude, BigDecimal longitude, BigDecimal radiusKm) {
        if (latitude == null || longitude == null) {
            throw new BizException("缺少经纬度参数");
        }
        BigDecimal radius = (radiusKm == null || radiusKm.signum() <= 0) ? DEFAULT_RADIUS_KM : radiusKm;
        return orgMapper.listNearby(latitude, longitude, radius, NEARBY_LIMIT);
    }

    /**
     * 库存增减（内部接口，《107》§SPEC-3.3）。
     *
     * <p>调用方为 OMS 的 {@code oms_outlet_stock_outbox} 补偿任务；{@code eventId} 是待发箱唯一键，
     * 已处理过的同一事件直接返回 false（Job 重投不重复增减）。
     * 库存列更新走单条原子 UPDATE（GREATEST 兜底不为负），不与读接口的可见范围校验耦合。</p>
     *
     * @return true=本次实际生效；false=幂等命中或网点不存在
     */
    public boolean changeStock(String eventId, Long orgId, Integer delta) {
        if (eventId == null || eventId.isBlank() || orgId == null || delta == null || delta == 0) {
            throw new BizException("库存变更参数不完整");
        }
        String key = STOCK_EVENT_KEY + eventId.trim();
        if (!tryMarkEvent(key)) {
            log.info("[网点] 库存事件 {} 已处理过，幂等跳过", eventId);
            return false;
        }
        int rows = orgMapper.changeStock(orgId, delta);
        if (rows == 0) {
            // 网点不存在（历史脏数据/已删除）：清掉幂等键，避免阻塞后续重建网点的同名事件
            try {
                redis.delete(key);
            } catch (Exception e) {
                log.warn("[网点] 清理幂等键失败：{}", e.getMessage());
            }
            log.warn("[网点] 库存变更目标网点 {} 不存在，事件 {} 未生效", orgId, eventId);
            return false;
        }
        return true;
    }

    /**
     * 批量库存增减（内部接口，《110》§3.2 库存同步批量化，2026-12-31）。
     *
     * <p>与单条 {@link #changeStock(String, Long, Integer)} 同语义，但把「逐条一次 UPDATE」压成
     * 「每个网点一次 UPDATE」：先逐条做 Redis 幂等标记，再把同 orgId 的 delta 求和，
     * 每网点一次 {@code GREATEST(current_stock + sum, 0)}。</p>
     *
     * <p>失败处理：某网点 UPDATE 抛异常时，把该网点本批已标记的幂等键删掉再上抛，
     * 保证待发箱重投时这条事件能重做（否则「键已标记、库存没加」就是永久丢一次变更）；
     * 已成功的其它网点键保留，重投时按幂等跳过，不会重复增减。</p>
     *
     * @return {applied=实际生效事件数, duplicated=幂等命中数, invalid=参数非法数,
     *         missing=网点不存在的网点数, orgs=合并后的网点数}
     */
    public Map<String, Object> changeStockBatch(List<OutletStockChangeItemDTO> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException("库存变更批次为空");
        }
        if (items.size() > STOCK_BATCH_MAX) {
            throw new BizException("单批库存变更不得超过 " + STOCK_BATCH_MAX + " 条");
        }
        int applied = 0;
        int duplicated = 0;
        int invalid = 0;
        Map<Long, Integer> deltaByOrg = new LinkedHashMap<>();
        Map<Long, List<String>> keysByOrg = new LinkedHashMap<>();
        for (OutletStockChangeItemDTO item : items) {
            if (item == null || item.getEventId() == null || item.getEventId().isBlank()
                    || item.getOrgId() == null || item.getDelta() == null || item.getDelta() == 0) {
                invalid++;
                continue;
            }
            String key = STOCK_EVENT_KEY + item.getEventId().trim();
            if (!tryMarkEvent(key)) {
                duplicated++;
                continue;
            }
            applied++;
            deltaByOrg.merge(item.getOrgId(), item.getDelta(), Integer::sum);
            keysByOrg.computeIfAbsent(item.getOrgId(), k -> new ArrayList<>()).add(key);
        }
        int missing = 0;
        for (Map.Entry<Long, Integer> entry : deltaByOrg.entrySet()) {
            Long orgId = entry.getKey();
            Integer sum = entry.getValue();
            if (sum == null || sum == 0) {
                // 同批 +1/-1 抵消：事件已标记生效，净变化为 0，不必碰库存列
                continue;
            }
            int rows;
            try {
                rows = orgMapper.changeStock(orgId, sum);
            } catch (RuntimeException e) {
                clearEventKeys(keysByOrg.get(orgId));
                throw e;
            }
            if (rows == 0) {
                // 网点不存在（历史脏数据/已删除）：清幂等键，与单条接口同口径
                clearEventKeys(keysByOrg.get(orgId));
                missing++;
                log.warn("[网点] 批量库存变更目标网点 {} 不存在，本批 {} 条事件未生效",
                        orgId, keysByOrg.get(orgId).size());
            }
        }
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("applied", applied);
        stat.put("duplicated", duplicated);
        stat.put("invalid", invalid);
        stat.put("missing", missing);
        stat.put("orgs", deltaByOrg.size());
        log.info("[网点] 批量库存变更：批次 {} 条 -> 生效 {} / 幂等 {} / 非法 {} / 网点缺失 {}，合并后 {} 个网点",
                items.size(), applied, duplicated, invalid, missing, deltaByOrg.size());
        return stat;
    }

    /**
     * 批量失败补偿：删掉本批已标记的幂等键（best-effort），让重投能重做。
     */
    private void clearEventKeys(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return;
        }
        for (String key : keys) {
            try {
                redis.delete(key);
            } catch (Exception e) {
                log.warn("[网点] 清理幂等键失败：{}", e.getMessage());
            }
        }
    }

    /**
     * 标记事件已处理。Redis 异常时返回 true（fail-open，优先保证库存变更可达，
     * dev 阶段可接受极低概率重复投递；由待发箱 uk_event_id 与人工对账兜底）。
     */
    private boolean tryMarkEvent(String key) {
        try {
            Boolean first = redis.opsForValue().setIfAbsent(key, "1", STOCK_EVENT_TTL);
            return !Boolean.FALSE.equals(first);
        } catch (Exception e) {
            log.warn("[网点] 幂等键写入失败，本次按未处理放行：{}", e.getMessage());
            return true;
        }
    }

    /**
     * 网点搬家：调整 parent_id 并整棵子树重算 tree_path（《107》§SPEC-4.2）。
     * 先过本网可见范围校验，再复用组织域移动算法，层级口径不在此另立。
     */
    public void relocate(Long id, Long newParentId) {
        requireVisible(id);
        orgService.relocate(id, newParentId);
    }

    /**
     * 三级网点库存汇总树（《107》§SPEC-4.1，大屏用）。
     *
     * <p>节点值取该机构<b>自身</b>登记的容量/库存，父节点不做事后累加（各层级机构均各自登记容量，
     * 累加会重复计数）；爆仓标记与 {@link #alert()} 同口径。系统态调用（内部端点）时无登录用户，
     * 可见范围为 null＝不按机构过滤，租户隔离仍由插件兜底。</p>
     */
    public List<OutletSummaryVO> summary() {
        List<CoreOrg> all = listVisible(null, visibleOrgIds(), null, null);
        Map<Long, List<CoreOrg>> byParent = all.stream()
                .collect(Collectors.groupingBy(o -> o.getParentId() == null ? 0L : o.getParentId()));
        return byParent.getOrDefault(0L, List.of()).stream()
                .map(o -> toSummaryVo(o, byParent))
                .collect(Collectors.toList());
    }

    // ---------------- 私有方法 ----------------

    /**
     * 查可见范围内的组织。orgType / countyId / parentId 均可空；scopeOrgIds 为空表示不按机构过滤。
     */
    private List<CoreOrg> listVisible(Integer orgType, List<Long> scopeOrgIds, Long countyId, Long parentId) {
        return orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .eq(orgType != null, CoreOrg::getOrgType, orgType)
                .in(scopeOrgIds != null && !scopeOrgIds.isEmpty(), CoreOrg::getId, scopeOrgIds)
                .eq(countyId != null, CoreOrg::getCountyId, countyId)
                .eq(parentId != null, CoreOrg::getParentId, parentId)
                .orderByAsc(CoreOrg::getSortValue)
                .orderByAsc(CoreOrg::getId));
    }

    /**
     * 取单个网点并校验可见范围
     */
    private CoreOrg requireVisible(Long id) {
        CoreOrg org = orgMapper.selectById(id);
        if (org == null) {
            throw new BizException("网点不存在");
        }
        List<Long> scope = visibleOrgIds();
        if (scope != null && !scope.isEmpty() && !scope.contains(id)) {
            throw new BizException("无权查看该网点");
        }
        return org;
    }

    /**
     * 组树并转汇总 VO：递归下钻，子节点挂在 children。
     */
    private OutletSummaryVO toSummaryVo(CoreOrg org, Map<Long, List<CoreOrg>> byParent) {
        OutletSummaryVO vo = new OutletSummaryVO();
        vo.setId(org.getId());
        vo.setName(org.getName());
        vo.setLevel(org.getLevel());
        vo.setOrgType(org.getOrgType());
        vo.setCountyId(org.getCountyId() == null ? null : org.getCountyId().longValue());
        vo.setCapacity(org.getCapacity());
        vo.setCurrentStock(org.getCurrentStock());
        int usage = usagePercent(org.getCurrentStock(), org.getCapacity());
        vo.setUsagePercent(usage);
        vo.setAlerted(org.getCapacity() != null && org.getCapacity() > 0
                && org.getAlertThreshold() != null && usage >= org.getAlertThreshold());
        byParent.getOrDefault(org.getId(), List.of())
                .forEach(child -> vo.getChildren().add(toSummaryVo(child, byParent)));
        return vo;
    }

    private List<CoreOrg> childrenOf(Long parentId, Map<Long, List<CoreOrg>> byParent) {
        List<CoreOrg> children = byParent.getOrDefault(parentId, List.of());
        children.forEach(o -> o.setChildren(childrenOf(o.getId(), byParent)));
        return children;
    }

    /**
     * 使用率 = 当前数 / 容量 × 100，向下取整；容量为空或 0 时返回 0（避免除零）
     */
    private int usagePercent(Integer current, Integer capacity) {
        if (capacity == null || capacity == 0 || current == null) {
            return 0;
        }
        return (int) Math.floor((double) current * 100 / capacity);
    }
}
