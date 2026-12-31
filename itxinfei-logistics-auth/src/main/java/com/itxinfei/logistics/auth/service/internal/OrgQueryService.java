package com.itxinfei.logistics.auth.service.internal;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.OrgTreeDTO;
import com.itxinfei.logistics.auth.config.CacheConfig;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 组织内部查询：供 /internal/org 端点调用，返回裸 DTO。
 * manager（负责人姓名）由 managerId 关联用户表批量装配。
 */
@Service
@RequiredArgsConstructor
public class OrgQueryService {

    private final CoreOrgMapper orgMapper;
    private final AuthUserMapper userMapper;
    /** 可见机构缓存改为事务提交后清理（同 C-2：@CacheEvict 清在提交前，并发读会回灌旧值） */
    private final PermCacheEvictor permCacheEvictor;

    /**
     * 按ID查询
     */
    @Cacheable(cacheNames = "org", key = "#id", unless = "#result == null")
    public OrgDTO get(Long id) {
        CoreOrg org = orgMapper.selectById(id);
        if (org == null) {
            return null;
        }
        return toDTO(org, loadManagerNames(List.of(org)));
    }

    /**
     * 按组织ID反查租户ID（绕过租户插件），供系统态定时任务解析租户。
     */
    public Long getTenantIdByOrgId(Long orgId) {
        if (orgId == null) {
            return null;
        }
        return orgMapper.selectTenantIdByOrgId(orgId);
    }

    /**
     * FEAT-022：计算用户的可见机构集合 = 主机构（sys_user.org_id）+ 其全部下级机构。
     *
     * <p>用于各业务服务的数据行级隔离：只按 parentId 树做广度优先收集，不依赖 tree_path 字符串格式
     * （tree_path 由组织保存链路维护，历史数据可能为空或不规范）。</p>
     *
     * <p>结果按 {@code orgScope} 缓存；用户调岗由 {@code UserService} 显式清缓存并刷新 token-session，
     * 保证「调岗即时生效」。返回空列表＝该用户没有可用数据范围（未登录/未挂机构/机构被删）。</p>
     */
    @Cacheable(cacheNames = CacheConfig.CACHE_ORG_SCOPE, key = "#userId", unless = "#result == null")
    public List<Long> scopeOrgIds(Long userId) {
        if (userId == null) {
            return List.of();
        }
        AuthUser user = userMapper.selectById(userId);
        if (user == null || user.getOrgId() == null) {
            return List.of();
        }
        Long rootId = user.getOrgId();
        List<CoreOrg> all = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .orderByAsc(CoreOrg::getId));
        Map<Long, List<CoreOrg>> byParent = all.stream()
                .collect(Collectors.groupingBy(o -> o.getParentId() == null ? 0L : o.getParentId()));
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(rootId);
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long current = queue.poll();
            for (CoreOrg child : byParent.getOrDefault(current, List.of())) {
                if (ids.add(child.getId())) {
                    queue.add(child.getId());
                }
            }
        }
        return new ArrayList<>(ids);
    }

    /**
     * FEAT-022：清除某用户的可见机构缓存（调岗/改主机构时调用），保证数据范围即时生效。
     *
     * <p>清理时机交给 {@link PermCacheEvictor}：调用方多在写事务内（如 {@code UserService.update}
     * 调岗分支），若在此处用 {@code @CacheEvict} 会清在提交前，并发读请求可能把未提交的旧范围
     * 回灌缓存，导致「已调岗但可见范围还是旧的」。</p>
     */
    public void evictScopeCache(Long userId) {
        permCacheEvictor.evictKeyAfterCommit(CacheConfig.CACHE_ORG_SCOPE, userId);
    }

    /**
     * 多条件查询。key 由 Spring 默认 SimpleKey 组合全部入参，多参数组合安全不串；
     * 但 sys_org 走租户隔离（不在 IGNORE_TABLES 白名单），key 必须带租户前缀，
     * 否则同参数不同租户会互相命中对方刚写入的缓存，造成跨租户机构串数据。
     */
    @Cacheable(cacheNames = "orgList", key = "T(com.itxinfei.logistics.common.context.TenantContextHolder).getTenantId() + ':' + #orgType + ':' + #ids + ':' + #countyId + ':' + #parentId + ':' + #parentIds")
    public List<OrgDTO> list(Integer orgType, List<Long> ids, Long countyId,
                             Long parentId, List<Long> parentIds) {
        List<CoreOrg> orgs = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .eq(orgType != null, CoreOrg::getOrgType, orgType)
                .in(ids != null && !ids.isEmpty(), CoreOrg::getId, ids)
                .eq(countyId != null, CoreOrg::getCountyId, countyId)
                .eq(parentId != null, CoreOrg::getParentId, parentId)
                .in(parentIds != null && !parentIds.isEmpty(), CoreOrg::getParentId, parentIds)
                .orderByAsc(CoreOrg::getSortValue)
                .orderByAsc(CoreOrg::getId));
        Map<Long, String> managerNames = loadManagerNames(orgs);
        return orgs.stream().map(o -> toDTO(o, managerNames)).collect(Collectors.toList());
    }

    /**
     * 村级末端（VLG-02）：按归属村查自提点（orgType 可空，默认 5 PICKUP_POINT）。
     * 独立端点避免改动 {@link #list} 签名影响既有 Feign 调用方。
     * 与 {@link #list} 同理，key 带租户前缀防跨租户串缓存。
     */
    @Cacheable(cacheNames = "orgList", key = "T(com.itxinfei.logistics.common.context.TenantContextHolder).getTenantId() + ':' + #orgType + ':' + #villageId")
    public List<OrgDTO> listByVillage(Integer orgType, Long villageId) {
        int type = orgType == null ? 5 : orgType;
        List<CoreOrg> orgs = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .eq(CoreOrg::getOrgType, type)
                .eq(villageId != null, CoreOrg::getVillageId, villageId)
                .orderByAsc(CoreOrg::getSortValue)
                .orderByAsc(CoreOrg::getId));
        Map<Long, String> managerNames = loadManagerNames(orgs);
        return orgs.stream().map(o -> toDTO(o, managerNames)).collect(Collectors.toList());
    }

    /**
     * 组织树。parentId 为 null / 空串均表示从根开始（兼容不同调用方传参）。
     *
     * <p>命中缓存后不再拉全表：写入口 {@code OrgService} 的增/改/删/停用均带
     * {@code @CacheEvict(allEntries = true)}，改完下一次读即回源重建。
     * 缓存 key 带租户（租户拦截器会给 selectList 追加 tenant_id 条件，结果与租户相关）。
     */
    @Cacheable(cacheNames = CacheConfig.CACHE_ORG_TREE,
            key = "T(com.itxinfei.logistics.common.context.TenantContextHolder).getTenantId() + ':' + (#parentId == null ? 'root' : #parentId.trim()) + ':' + #flag")
    public List<OrgTreeDTO> tree(String parentId, Boolean flag) {
        Long rootId = StringUtils.hasText(parentId) ? Long.valueOf(parentId.trim()) : 0L;
        List<CoreOrg> all = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .orderByAsc(CoreOrg::getSortValue)
                .orderByAsc(CoreOrg::getId));
        Map<Long, List<CoreOrg>> byParent = all.stream()
                .collect(Collectors.groupingBy(o -> o.getParentId() == null ? 0L : o.getParentId()));
        return buildTree(byParent.getOrDefault(rootId, List.of()), byParent);
    }

    /**
     * 分页模糊查询附近组织（按距离升序）
     */
    public PageResponse<OrgDTO> pageLike(Integer pageSize, Integer page, String keyword,
                                         Long cityId, String latitude, String longitude) {
        long pageNo = page == null ? 1 : page;
        long size = pageSize == null ? 10 : pageSize;
        IPage<CoreOrg> result = orgMapper.pageLike(new Page<>(PageQuery.normalizePage(pageNo, size), PageQuery.normalizeSize(pageNo, size)),
                cityId, keyword, latitude, longitude);
        List<OrgDTO> items = result.getRecords().stream()
                .map(this::toSimpleDTO).collect(Collectors.toList());
        return PageResponse.<OrgDTO>builder()
                .counts(result.getTotal())
                .page((int) result.getCurrent())
                .pagesize((int) result.getSize())
                .pages(result.getPages())
                .items(items)
                .build();
    }

    /**
     * 按区行政区划ID集合查询某类组织
     */
    public List<OrgDTO> listByCountyIds(Integer orgType, List<Long> countyIds) {
        if (countyIds == null || countyIds.isEmpty()) {
            return List.of();
        }
        List<CoreOrg> orgs = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .eq(orgType != null, CoreOrg::getOrgType, orgType)
                .in(CoreOrg::getCountyId, countyIds));
        Map<Long, String> managerNames = loadManagerNames(orgs);
        return orgs.stream().map(o -> toDTO(o, managerNames)).collect(Collectors.toList());
    }

    // ---------------- 私有方法 ----------------

    /**
     * 递归组装组织树 DTO
     */
    private List<OrgTreeDTO> buildTree(List<CoreOrg> nodes, Map<Long, List<CoreOrg>> byParent) {
        List<OrgTreeDTO> tree = new ArrayList<>();
        for (CoreOrg node : nodes) {
            OrgTreeDTO dto = new OrgTreeDTO();
            mapOrgFields(node, dto);
            List<CoreOrg> children = byParent.get(node.getId());
            if (children != null && !children.isEmpty()) {
                dto.setChildren(buildTree(children, byParent));
            }
            tree.add(dto);
        }
        return tree;
    }

    /**
     * 批量加载负责人姓名，返回 managerId -> name
     */
    private Map<Long, String> loadManagerNames(List<CoreOrg> orgs) {
        Set<Long> managerIds = orgs.stream()
                .map(CoreOrg::getManagerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (managerIds.isEmpty()) {
            return Map.of();
        }
        List<AuthUser> managers = userMapper.selectList(Wrappers.<AuthUser>lambdaQuery()
                .in(AuthUser::getId, managerIds));
        return managers.stream()
                .collect(Collectors.toMap(AuthUser::getId, AuthUser::getName, (a, b) -> a));
    }

    private OrgDTO toDTO(CoreOrg org, Map<Long, String> managerNames) {
        OrgDTO dto = toSimpleDTO(org);
        if (org.getManagerId() != null) {
            dto.setManager(managerNames.get(org.getManagerId()));
        }
        return dto;
    }

    private OrgDTO toSimpleDTO(CoreOrg org) {
        OrgDTO dto = new OrgDTO();
        mapOrgFields(org, dto);
        return dto;
    }

    /**
     * 把实体字段写入组织 DTO。同名同类型字段走 copyProperties；
     * 类型不一致字段（status、经纬度、省市区ID）手工转换——这些字段 copyProperties 会跳过。
     */
    private void mapOrgFields(CoreOrg org, OrgDTO dto) {
        BeanUtils.copyProperties(org, dto);
        dto.setStatus(org.getStatus() != null && org.getStatus() == 1);
        dto.setLongitude(org.getLongitude() == null ? null : org.getLongitude().toPlainString());
        dto.setLatitude(org.getLatitude() == null ? null : org.getLatitude().toPlainString());
        dto.setProvinceId(org.getProvinceId() == null ? null : org.getProvinceId().longValue());
        dto.setCityId(org.getCityId() == null ? null : org.getCityId().longValue());
        dto.setCountyId(org.getCountyId() == null ? null : org.getCountyId().longValue());
        // 归属村：实体 Integer、DTO Long，copyProperties 类型不一致会跳过，须手工转
        dto.setVillageId(org.getVillageId() == null ? null : org.getVillageId().longValue());
    }
}
