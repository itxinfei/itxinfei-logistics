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
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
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

    private final CoreOrgMapper orgMapper;
    private final AuthUserMapper userMapper;

    /**
     * 当前租户的组织树
     */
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
    @CacheEvict(cacheNames = {"org", "orgList"}, allEntries = true)
    public Long save(CoreOrg org) {
        checkPickupPoint(org);
        org.setId(null);
        Long parentId = org.getParentId() == null ? 0L : org.getParentId();
        org.setParentId(parentId);
        String prefix = buildParentPathPrefix(parentId);
        org.setTreePath(prefix);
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
    @CacheEvict(cacheNames = {"org", "orgList"}, allEntries = true)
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
        // treePath 已在移动中处理，避免被入参里的旧值覆盖；tenantId 不在此更新
        org.setTreePath(null);
        org.setUpdateBy(StpUtil.getLoginIdAsLong());
        org.setUpdateTime(LocalDateTime.now());
        orgMapper.updateById(org);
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
    @CacheEvict(cacheNames = {"org", "orgList"}, allEntries = true)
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
    @CacheEvict(cacheNames = {"org", "orgList"}, allEntries = true)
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
        for (CoreOrg node : subTree) {
            String shifted = newTreePath + node.getTreePath().substring(oldTreePath.length());
            CoreOrg patch = new CoreOrg();
            patch.setId(node.getId());
            patch.setTreePath(shifted);
            orgMapper.updateById(patch);
        }
        return newTreePath;
    }
}
