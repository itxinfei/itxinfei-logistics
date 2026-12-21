package com.itxinfei.logistics.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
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

    private final CoreOrgMapper orgMapper;
    private final OrgQueryService orgQueryService;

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
