package com.itxinfei.logistics.auth.service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.enums.org.OrgType;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 组织管理：树形查询、新增、修改（支持移动子树）、删除。
 * 租户隔离由 TenantLineInnerInterceptor 自动处理。
 */
@Service
@RequiredArgsConstructor
public class OrgService {

    /**
     * 网点行政层级封顶：县(1)→镇(2)→村(3)，出现更深层级（运营异常/超深桩）一律按村级 3 处理。
     */
    private static final int MAX_ORG_LEVEL = 3;

    /**
     * 自提点机构类型（org_type=5，对齐 {@link OrgType#PICKUP_POINT}），固定落村级 level=3。
     */
    private static final int ORG_TYPE_PICKUP_POINT = 5;

    /**
     * 父链上溯跳数护栏，防御脏数据成环（正常网点子树 ≤3 层）。
     */
    private static final int LEVEL_ANCESTOR_GUARD = 32;

    private final CoreOrgMapper orgMapper;
    private final AuthUserMapper userMapper;

    /**
     * 当前租户的组织树。
     *
     * <p>《110》§3.2「网点树查询」：每次全表 selectList 是 10000 站点规模下的重复读热点，
     * 这里按租户缓存整棵树；本类的增/改/删/停用方法均带 {@code @CacheEvict} 全清，改完下一次读即回源。
     * 缓存对象为只读展示用（含 children 引用链），调用方不得就地修改。
     */
    @Cacheable(cacheNames = "orgTree", key = "T(com.itxinfei.logistics.common.context.TenantContextHolder).getTenantId() + ':app'")
    public List<CoreOrg> tree() {
        List<CoreOrg> all = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .orderByAsc(CoreOrg::getSortValue)
                .orderByAsc(CoreOrg::getId));
        Map<Long, List<CoreOrg>> childrenByParent = all.stream()
                .collect(Collectors.groupingBy(o -> o.getParentId() == null ? 0L : o.getParentId()));
        all.forEach(o -> o.setChildren(childrenByParent.get(o.getId())));
        return childrenByParent.getOrDefault(0L, List.of());
    }

    /**
     * 组织详情
     */
    public CoreOrg detail(Long id) {
        CoreOrg org = orgMapper.selectById(id);
        if (org == null) {
            throw new BizException("组织不存在");
        }
        return org;
    }

    /**
     * 新增组织，返回新ID
     */
    @CacheEvict(cacheNames = {"org", "orgList", "orgTree"}, allEntries = true)
    public Long save(CoreOrg org) {
        checkPickupPoint(org);
        org.setId(null);
        Long parentId = org.getParentId() == null ? 0L : org.getParentId();
        org.setParentId(parentId);
        String prefix = buildParentPathPrefix(parentId);
        org.setTreePath(prefix);
        // 《107》P1-1.b：level 由上级派生（服务端权威），仅网点类（org_type 4/5）有值，非网点置 NULL。
        org.setLevel(resolveLevelByParent(org, parentId));
        org.setCreateBy(StpUtil.getLoginIdAsLong());
        org.setCreateTime(LocalDateTime.now());
        orgMapper.insert(org);
        // 落库拿到雪花 ID 后回填自身到路径（根级约定路径为 ","，无需回填）
        if (parentId != 0L) {
            String full = prefix + org.getId() + ",";
            org.setTreePath(full);
            orgMapper.update(null, Wrappers.<CoreOrg>lambdaUpdate()
                    .eq(CoreOrg::getId, org.getId())
                    .set(CoreOrg::getTreePath, full));
        }
        return org.getId();
    }

    /**
     * 修改组织。parentId 变化时移动整棵子树并刷新 tree_path。
     */
    @CacheEvict(cacheNames = {"org", "orgList", "orgTree"}, allEntries = true)
    public void update(CoreOrg org) {
        if (org.getId() == null) {
            throw new BizException("缺少组织ID");
        }
        CoreOrg exist = orgMapper.selectById(org.getId());
        if (exist == null) {
            throw new BizException("组织不存在");
        }
        // VLG-02：自提点必须归属村（前端已拦，此处防绕过）
        checkPickupPoint(org);
        // SYS-05：把机构从启用改为停用时做占用校验（有下级机构或启用账号则拒绝，
        // 提示先调岗/迁移；历史单据保留机构快照不迁移）。在途业务校验在业务域，此处不跨库。
        boolean disabling = org.getStatus() != null && org.getStatus() == 0
                && Integer.valueOf(1).equals(exist.getStatus());
        if (disabling) {
            guardBeforeDisable(org.getId());
        }
        Long newParentId = org.getParentId() == null ? 0L : org.getParentId();
        String newTreePath = exist.getTreePath();
        if (!newParentId.equals(exist.getParentId())) {
            newTreePath = moveSubTree(exist, newParentId);
        }
        // 《107》P1-1.b：level 服务端按「上级网点」权威派生，不信任入参携带的旧值。
        Integer derivedLevel = resolveLevelByParent(org, newParentId);
        org.setLevel(derivedLevel);
        // treePath 已在移动中处理，避免被入参里的旧值覆盖；tenantId 不在此更新
        org.setTreePath(null);
        org.setUpdateBy(StpUtil.getLoginIdAsLong());
        org.setUpdateTime(LocalDateTime.now());
        orgMapper.updateById(org);
        // level 置 NULL（非网点类）时 updateById 不写 null，需显式清列，避免残留历史默认值
        if (derivedLevel == null && exist.getLevel() != null) {
            orgMapper.update(null, Wrappers.<CoreOrg>lambdaUpdate()
                    .set(CoreOrg::getLevel, null)
                    .eq(CoreOrg::getId, org.getId()));
        }
        // VLG-02：类型不再是自提点时，清掉可能残留的归属村（updateById 不更新 null，需显式 set）
        if (!Integer.valueOf(OrgType.PICKUP_POINT.getType()).equals(org.getOrgType())
                && org.getVillageId() == null) {
            orgMapper.update(null, Wrappers.<CoreOrg>lambdaUpdate()
                    .set(CoreOrg::getVillageId, null)
                    .eq(CoreOrg::getId, org.getId()));
        }
    }

    /**
     * 搬迁组织到新的上级：整棵子树重算 tree_path，并落 parent_id 本身。
     *
     * <p>K1 网点「搬家」的独立入口（《107》§SPEC-4.2），与 {@link #update} 共用
     * {@link #moveSubTree} 的移动算法，不复制一份实现。层级/自提点口径沿用组织域既有规则。</p>
     */
    @CacheEvict(cacheNames = {"org", "orgList", "orgTree"}, allEntries = true)
    public void relocate(Long id, Long newParentId) {
        CoreOrg self = orgMapper.selectById(id);
        if (self == null) {
            throw new BizException("组织不存在");
        }
        long target = newParentId == null ? 0L : newParentId;
        // moveSubTree 依赖自身旧路径做前缀替换，缺失时无法安全搬迁
        if (self.getTreePath() == null || self.getTreePath().isBlank()) {
            throw new BizException("该机构缺少树路径，无法搬迁");
        }
        moveSubTree(self, target);
        orgMapper.update(null, Wrappers.<CoreOrg>lambdaUpdate()
                .set(CoreOrg::getParentId, target)
                .eq(CoreOrg::getId, id));
    }

    /**
     * 自提点口径守卫：org_type=5 必须带归属村。
     */
    private void checkPickupPoint(CoreOrg org) {
        if (Integer.valueOf(OrgType.PICKUP_POINT.getType()).equals(org.getOrgType())
                && org.getVillageId() == null) {
            throw new BizException("自提点必须选择归属村");
        }
    }

    /**
     * 删除组织：存在下级时拒绝
     */
    @CacheEvict(cacheNames = {"org", "orgList", "orgTree"}, allEntries = true)
    public void remove(Long id) {
        Long childCount = orgMapper.selectCount(Wrappers.<CoreOrg>lambdaQuery()
                .eq(CoreOrg::getParentId, id));
        if (childCount != null && childCount > 0) {
            throw new BizException("存在下级组织，请先删除下级组织");
        }
        orgMapper.deleteById(id);
    }

    /**
     * SYS-05 停用前占用校验：本机构子树内仍有启用账号时拒绝停用。
     * 子树判定用 tree_path 前缀（,id, 出现在后代 tree_path 中）+ 本机构直接挂载。
     */
    private void guardBeforeDisable(Long orgId) {
        String token = "," + orgId + ",";
        // 本机构 + tree_path 中含 ,orgId, 的全部后代
        List<CoreOrg> subtree = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .eq(CoreOrg::getId, orgId)
                .or().like(CoreOrg::getTreePath, token));
        List<Long> orgIds = subtree.stream().map(CoreOrg::getId).toList();
        Long activeUsers = userMapper.selectCount(Wrappers.<AuthUser>lambdaQuery()
                .in(AuthUser::getOrgId, orgIds)
                .eq(AuthUser::getStatus, 1));
        if (activeUsers != null && activeUsers > 0) {
            throw new BizException("该机构（或其下级）下仍有 " + activeUsers
                    + " 个启用账号，请先调岗或停用账号后再停用机构");
        }
    }

    /**
     * 计算挂到指定父节点下的父链前缀：根级为 {@code ","}；非根取父节点 tree_path（已含父自身）。
     * 子节点最终路径由 {@code save} 在 insert 后追加自身 ID 得到，形如 {@code ,1,2,<自身>,}。
     */
    private String buildParentPathPrefix(Long parentId) {
        if (parentId == null || parentId == 0L) {
            return ",";
        }
        CoreOrg parent = orgMapper.selectById(parentId);
        if (parent == null) {
            throw new BizException("所选上级组织不存在");
        }
        String path = parent.getTreePath();
        return path == null || path.isBlank() ? "," : path;
    }

    /**
     * 校验移动合法性，并把本节点及全部后代的 tree_path 前缀替换为新位置，返回本节点新 tree_path。
     */
    private String moveSubTree(CoreOrg self, Long newParentId) {
        if (newParentId.equals(self.getId())) {
            throw new BizException("不能将组织自身设为上级");
        }
        String newTreePath;
        if (newParentId == 0L) {
            newTreePath = ",";
        } else {
            CoreOrg newParent = orgMapper.selectById(newParentId);
            if (newParent == null) {
                throw new BizException("所选上级组织不存在");
            }
            // 新父的祖先链里若含本节点，说明它是本节点的后代，移动会成环
            String parentPath = newParent.getTreePath();
            if (parentPath != null && parentPath.contains("," + self.getId() + ",")) {
                throw new BizException("不能将组织移动到它的下级组织下");
            }
            // 新路径 = 新父链（已含父自身）+ 本节点 ID；不再重复拼接 newParentId
            newTreePath = (parentPath == null || parentPath.isBlank() ? "," : parentPath)
                    + self.getId() + ",";
        }

        String oldTreePath = self.getTreePath();
        // 本节点 + 祖先链包含本节点的全部后代
        List<CoreOrg> subTree = orgMapper.selectList(Wrappers.<CoreOrg>lambdaQuery()
                .and(w -> w.eq(CoreOrg::getId, self.getId())
                        .or().like(CoreOrg::getTreePath, "," + self.getId() + ",")));
        // 父先于子处理：后代 level 依赖其网点父链，先刷新父，子走库时取到的是新值
        subTree.sort(Comparator.comparingInt(n -> n.getTreePath() == null ? 0 : n.getTreePath().length()));
        for (CoreOrg node : subTree) {
            String shifted = newTreePath + node.getTreePath().substring(oldTreePath.length());
            CoreOrg patch = new CoreOrg();
            patch.setId(node.getId());
            patch.setTreePath(shifted);
            // 移动后重算 level：本节点挂到新父，其余后代父链不变（parentId 未动），沿用既有上溯口径
            Long effParent = node.getId().equals(self.getId()) ? newParentId : node.getParentId();
            patch.setLevel(resolveLevelByParent(node, effParent));
            orgMapper.updateById(patch);
        }
        return newTreePath;
    }

    /**
     * 《107》P1-1.b level 语义治理（方案A）：按「最近网点祖先」派生行政层级，服务端权威，不信任入参旧值。
     *
     * <p>口径：仅网点类机构（{@code org_type ∈ {4 网点, 5 自提点}}）参与行政分级；非网点（分公司/一二转运中心）
     * 返回 {@code null}（列置 NULL，与 treePath/经营类型正交）。自提点固定村级 3。网点则沿 parent_id 上溯，
     * 跳过非网点祖先，命中第一个有 level 的网点祖先后取「父+1」封顶 3；无网点祖先即网点子树根，视为县根 1。</p>
     *
     * <p>性能：上溯通常 ≤3 跳（县级主机构不挂 parent，树浅），护栏 {@value #LEVEL_ANCESTOR_GUARD} 防脏数据成环。
     * 10000 网点级联/回填不依赖本方法，走 SQL 递归（见回填迁移）。调用点（save/update/moveSubTree）已持事务，
     * 父 level 在同事务内先落库，本方法 selectById 读得到。</p>
     *
     * <p>⚠️ 前置：DB 列须先改为可空（迁移 V..._org_level_nullable），否则非网点返回 null 会撞
     * {@code NOT NULL DEFAULT 3}。存量脏值（dev 全为默认 3）由回填迁移按同口径纠正。</p>
     */
    private Integer resolveLevelByParent(CoreOrg org, Long parentId) {
        Integer orgType = org == null ? null : org.getOrgType();
        if (orgType == null || (orgType != 4 && orgType != ORG_TYPE_PICKUP_POINT)) {
            return null;
        }
        if (orgType == ORG_TYPE_PICKUP_POINT) {
            return 3;
        }
        Integer parentLevel = null;
        Long cur = parentId;
        int guard = 0;
        while (cur != null && cur != 0L && guard < LEVEL_ANCESTOR_GUARD) {
            CoreOrg parent = orgMapper.selectById(cur);
            if (parent == null) {
                break;
            }
            Integer parentType = parent.getOrgType();
            if (parentType != null && (parentType == 4 || parentType == ORG_TYPE_PICKUP_POINT)
                    && parent.getLevel() != null) {
                parentLevel = Math.min(parent.getLevel(), MAX_ORG_LEVEL);
                break;
            }
            cur = parent.getParentId();
            guard++;
        }
        return parentLevel == null ? 1 : Math.min(parentLevel + 1, MAX_ORG_LEVEL);
    }
}
