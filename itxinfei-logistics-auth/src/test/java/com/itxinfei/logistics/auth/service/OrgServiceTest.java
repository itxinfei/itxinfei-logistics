package com.itxinfei.logistics.auth.service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 组织服务单测（SYS-05/VLG-02）：树形查询、treePath 维护、移动子树防成环、停用占用校验。
 *
 * <p>两条业务红线重点锁死：① 自提点（org_type=5）必须带归属村，save/update 都拦；
 * ② 机构从启用改停用时若本机构子树内仍有启用账号，拒绝停用——防止产生无归属组织的孤儿账号。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("组织服务")
class OrgServiceTest {

    @Mock
    private CoreOrgMapper orgMapper;
    @Mock
    private AuthUserMapper userMapper;

    private OrgService service;

    /** lambdaQuery/lambdaUpdate 需实体表单元数据，纯单测环境手动注册 */
    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, CoreOrg.class);
        TableInfoHelper.initTableInfo(assistant, AuthUser.class);
    }

    @BeforeEach
    void setUp() {
        service = new OrgService(orgMapper, userMapper);
    }

    // ---------- 样本 ----------

    private CoreOrg org(Long id, Long parentId, String name) {
        CoreOrg o = new CoreOrg();
        o.setId(id);
        o.setParentId(parentId);
        o.setName(name);
        o.setOrgType(1);
        o.setStatus(1);
        o.setSortValue(id == null ? 1 : id.intValue());
        return o;
    }

    /** 三层样本：总部(1) → 华南(2) → 深圳(3)，另有独立分支(4) */
    private List<CoreOrg> threeLevels() {
        List<CoreOrg> all = new ArrayList<>();
        CoreOrg hq = org(1L, 0L, "总部");
        hq.setTreePath(",");
        all.add(hq);
        CoreOrg hn = org(2L, 1L, "华南");
        hn.setTreePath(",1,");
        all.add(hn);
        CoreOrg sz = org(3L, 2L, "深圳");
        sz.setTreePath(",1,2,");
        all.add(sz);
        CoreOrg hb = org(4L, 0L, "华北");
        hb.setTreePath(",");
        all.add(hb);
        return all;
    }

    private MockedStatic<StpUtil> loginAs(long userId) {
        MockedStatic<StpUtil> stp = mockStatic(StpUtil.class);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
        return stp;
    }

    @AfterEach
    void tearDown() {
        // MockedStatic 由 try-with-resources 自动关闭，此处无需处理
    }

    // ---------- tree / detail ----------

    @Test
    @DisplayName("tree：按父子关系组树并保留层级")
    void testTreeBuildsHierarchy() {
        when(orgMapper.selectList(any())).thenReturn(threeLevels());

        List<CoreOrg> tree = service.tree();

        assertEquals(2, tree.size(), "根级应为 总部/华北");
        CoreOrg hq = tree.stream().filter(o -> o.getName().equals("总部")).findFirst().orElseThrow();
        assertEquals(1, hq.getChildren().size());
        CoreOrg hn = hq.getChildren().get(0);
        assertEquals("华南", hn.getName());
        assertEquals("深圳", hn.getChildren().get(0).getName());
    }

    @Test
    @DisplayName("detail：不存在报业务异常")
    void testDetailMissing() {
        when(orgMapper.selectById(9L)).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.detail(9L));
        assertEquals("组织不存在", ex.getMessage());
    }

    // ---------- save ----------

    @Test
    @DisplayName("save：写 treePath/createBy，返回新 ID")
    void testSaveFillsTreePathAndAuditor() {
        doAnswer(inv -> {
            ((CoreOrg) inv.getArgument(0)).setId(50L);
            return 1;
        }).when(orgMapper).insert(any(CoreOrg.class));

        CoreOrg form = org(null, 0L, "新网点");
        try (MockedStatic<StpUtil> stp = loginAs(888L)) {
            Long id = service.save(form);
            assertEquals(50L, id);
        }

        ArgumentCaptor<CoreOrg> captor = ArgumentCaptor.forClass(CoreOrg.class);
        verify(orgMapper).insert(captor.capture());
        CoreOrg saved = captor.getValue();
        assertEquals(50L, saved.getId(), "insert 后实体带上雪花 ID");
        assertEquals(",", saved.getTreePath(), "根级 treePath 为 ,");
        assertEquals(888L, saved.getCreateBy());
    }

    @Test
    @DisplayName("save：挂到非根父级下用父级路径做前缀；父级不存在拒绝")
    void testSaveUnderParent() {
        CoreOrg parent = org(2L, 1L, "华南");
        parent.setTreePath(",1,2,");
        when(orgMapper.selectById(2L)).thenReturn(parent);

        CoreOrg form = org(null, 2L, "深圳");
        doAnswer(inv -> {
            ((CoreOrg) inv.getArgument(0)).setId(3L);
            return 1;
        }).when(orgMapper).insert(any(CoreOrg.class));
        try (MockedStatic<StpUtil> stp = loginAs(1L)) {
            service.save(form);
        }
        ArgumentCaptor<CoreOrg> captor = ArgumentCaptor.forClass(CoreOrg.class);
        verify(orgMapper).insert(captor.capture());
        // 修复后：treePath = 父链（已含父自身 ",1,2,"）+ 自身 ID 3 + ","
        assertEquals(",1,2,3,", captor.getValue().getTreePath());

        when(orgMapper.selectById(7L)).thenReturn(null);
        CoreOrg bad = org(null, 7L, "孤儿");
        BizException ex = assertThrows(BizException.class, () -> service.save(bad));
        assertTrue(ex.getMessage().contains("上级组织不存在"));
    }

    @Test
    @DisplayName("save：自提点未选归属村拒绝（VLG-02）")
    void testSavePickupPointRequiresVillage() {
        CoreOrg pickup = org(null, 0L, "村口小卖部");
        pickup.setOrgType(5);
        pickup.setVillageId(null);
        assertTrue(assertThrows(BizException.class, () -> service.save(pickup)).getMessage()
                .contains("自提点必须选择归属村"));
        verify(orgMapper, never()).insert(any(CoreOrg.class));
    }

    // ---------- update ----------

    @Test
    @DisplayName("update：缺 ID 或记录不存在拒绝")
    void testUpdateGuards() {
        CoreOrg noId = org(null, 0L, "x");
        assertTrue(assertThrows(BizException.class, () -> service.update(noId)).getMessage()
                .contains("缺少组织ID"));

        CoreOrg notFound = org(9L, 0L, "x");
        when(orgMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.update(notFound)).getMessage()
                .contains("组织不存在"));
    }

    @Test
    @DisplayName("update：未移动父级时只 updateById，不额外 lambdaUpdate")
    void testUpdateWithoutMoveOnlyUpdates() {
        CoreOrg exist = threeLevels().get(0); // 总部，parentId=0
        when(orgMapper.selectById(1L)).thenReturn(exist);

        CoreOrg form = org(1L, 0L, "总部更名");
        form.setVillageId(9L); // 非自提点且带归属村 → 不触发清村的额外 update
        try (MockedStatic<StpUtil> stp = loginAs(2L)) {
            service.update(form);
        }

        ArgumentCaptor<CoreOrg> captor = ArgumentCaptor.forClass(CoreOrg.class);
        verify(orgMapper).updateById(captor.capture());
        assertEquals("总部更名", captor.getValue().getName());
        assertNull(captor.getValue().getTreePath(), "update 会把 treePath 置空，防被入参旧值覆盖");
        verify(orgMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("update：移动子树时不能把自身设为上级")
    void testUpdateRejectsSelfAsParent() {
        CoreOrg self = org(1L, 0L, "总部");
        self.setTreePath(",");
        when(orgMapper.selectById(1L)).thenReturn(self);

        CoreOrg form = org(1L, 1L, "总部");
        assertTrue(assertThrows(BizException.class, () -> service.update(form)).getMessage()
                .contains("自身设为上级"));
    }

    @Test
    @DisplayName("update：不能移动到本节点的下级之下（防成环）")
    void testUpdateRejectsDescendantAsParent() {
        CoreOrg self = org(1L, 0L, "总部");
        self.setTreePath(",");
        when(orgMapper.selectById(1L)).thenReturn(self);

        CoreOrg child = org(2L, 1L, "华南");
        child.setTreePath(",1,2,");
        when(orgMapper.selectById(2L)).thenReturn(child);

        CoreOrg form = org(1L, 2L, "总部");
        assertTrue(assertThrows(BizException.class, () -> service.update(form)).getMessage()
                .contains("下级组织下"));
    }

    @Test
    @DisplayName("update：移动父级时批量改写子树 treePath")
    void testUpdateMoveRefreshesSubTreePaths() {
        CoreOrg self = org(2L, 1L, "华南");
        self.setTreePath(",1,2,");
        when(orgMapper.selectById(2L)).thenReturn(self);

        CoreOrg newParent = org(4L, 0L, "华北");
        newParent.setTreePath(",");
        when(orgMapper.selectById(4L)).thenReturn(newParent);

        List<CoreOrg> subTree = new ArrayList<>();
        subTree.add(self);
        CoreOrg grand = org(3L, 2L, "深圳");
        grand.setTreePath(",1,2,3,");
        subTree.add(grand);
        when(orgMapper.selectList(any())).thenReturn(subTree);

        CoreOrg form = org(2L, 4L, "华南");
        try (MockedStatic<StpUtil> stp = loginAs(2L)) {
            service.update(form);
        }

        ArgumentCaptor<CoreOrg> captor = ArgumentCaptor.forClass(CoreOrg.class);
        // 三次 updateById：moveSubTree 内本节点 + 1 个后代，最后 update() 再回写入参实体
        verify(orgMapper, times(3)).updateById(captor.capture());
        List<CoreOrg> patches = captor.getAllValues();
        assertEquals(",2,", patches.get(0).getTreePath(), "本节点新路径=新父链(根前缀)+自身 2");
        assertEquals(",2,3,", patches.get(1).getTreePath(), "后代前缀随之平移");
    }

    @Test
    @DisplayName("update：启用改停用且子树内有启用账号时拒绝（SYS-05）")
    void testUpdateDisableGuardedByActiveUsers() {
        CoreOrg exist = org(1L, 0L, "总部");
        exist.setStatus(1);
        when(orgMapper.selectById(1L)).thenReturn(exist);
        when(orgMapper.selectList(any())).thenReturn(List.of(exist));
        when(userMapper.selectCount(any())).thenReturn(2L);

        CoreOrg form = org(1L, 0L, "总部");
        form.setStatus(0);
        BizException ex = assertThrows(BizException.class, () -> service.update(form));
        assertTrue(ex.getMessage().contains("启用账号"), "message=" + ex.getMessage());
        verify(orgMapper, never()).updateById(any(CoreOrg.class));
    }

    @Test
    @DisplayName("update：停用且子树内无启用账号时放行")
    void testUpdateDisableAllowedWhenNoActiveUsers() {
        CoreOrg exist = org(1L, 0L, "总部");
        exist.setStatus(1);
        when(orgMapper.selectById(1L)).thenReturn(exist);
        when(orgMapper.selectList(any())).thenReturn(List.of(exist));
        when(userMapper.selectCount(any())).thenReturn(0L);

        CoreOrg form = org(1L, 0L, "总部");
        form.setStatus(0);
        try (MockedStatic<StpUtil> stp = loginAs(2L)) {
            service.update(form);
        }
        assertEquals(0, form.getStatus(), "入参实体被改写为停用");
    }

    @Test
    @DisplayName("update：非自提点且归属村为空时显式清村（防残留）")
    void testUpdateClearsVillageForNonPickup() {
        CoreOrg exist = org(1L, 0L, "总部");
        exist.setOrgType(5);
        exist.setVillageId(9L);
        when(orgMapper.selectById(1L)).thenReturn(exist);

        CoreOrg form = org(1L, 0L, "总部");
        form.setOrgType(1);
        form.setVillageId(null);
        try (MockedStatic<StpUtil> stp = loginAs(2L)) {
            service.update(form);
        }

        verify(orgMapper).update(eq(null), any());
    }

    // ---------- relocate（K1 网点搬家） ----------

    @Test
    @DisplayName("relocate：改 parent_id 并整棵子树平移 treePath")
    void testRelocateMovesSubTreeAndParent() {
        CoreOrg self = org(2L, 1L, "华南");
        self.setTreePath(",1,2,");
        when(orgMapper.selectById(2L)).thenReturn(self);

        CoreOrg newParent = org(4L, 0L, "华北");
        newParent.setTreePath(",");
        when(orgMapper.selectById(4L)).thenReturn(newParent);

        List<CoreOrg> subTree = new ArrayList<>();
        subTree.add(self);
        CoreOrg grand = org(3L, 2L, "深圳");
        grand.setTreePath(",1,2,3,");
        subTree.add(grand);
        when(orgMapper.selectList(any())).thenReturn(subTree);

        service.relocate(2L, 4L);

        ArgumentCaptor<CoreOrg> captor = ArgumentCaptor.forClass(CoreOrg.class);
        // moveSubTree 内本节点 + 1 个后代各一次 updateById
        verify(orgMapper, times(2)).updateById(captor.capture());
        assertEquals(",2,", captor.getAllValues().get(0).getTreePath(), "本节点挂到根前缀下");
        assertEquals(",2,3,", captor.getAllValues().get(1).getTreePath(), "后代前缀随之平移");
        verify(orgMapper).update(eq(null), any());
    }

    @Test
    @DisplayName("relocate：自身设为上级、下级成环、目标不存在均拒绝")
    void testRelocateGuards() {
        CoreOrg self = org(1L, 0L, "总部");
        self.setTreePath(",");
        when(orgMapper.selectById(1L)).thenReturn(self);
        assertTrue(assertThrows(BizException.class, () -> service.relocate(1L, 1L)).getMessage()
                .contains("自身设为上级"));

        CoreOrg child = org(2L, 1L, "华南");
        child.setTreePath(",1,2,");
        when(orgMapper.selectById(2L)).thenReturn(child);
        assertTrue(assertThrows(BizException.class, () -> service.relocate(1L, 2L)).getMessage()
                .contains("下级组织下"));

        when(orgMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.relocate(1L, 9L)).getMessage()
                .contains("上级组织不存在"));
    }

    @Test
    @DisplayName("relocate：缺 treePath 或记录不存在拒绝")
    void testRelocateRequiresPathAndExists() {
        when(orgMapper.selectById(8L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.relocate(8L, 0L)).getMessage()
                .contains("组织不存在"));

        CoreOrg noPath = org(7L, 0L, "孤儿网点");
        noPath.setTreePath(null);
        when(orgMapper.selectById(7L)).thenReturn(noPath);
        assertTrue(assertThrows(BizException.class, () -> service.relocate(7L, 0L)).getMessage()
                .contains("缺少树路径"));
    }

    // ---------- remove ----------

    @Test
    @DisplayName("remove：有下级拒绝；无下级才删")
    void testRemoveGuardsChildren() {
        when(orgMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class, () -> service.remove(1L));
        assertTrue(ex.getMessage().contains("存在下级组织"));

        when(orgMapper.selectCount(any())).thenReturn(0L);
        service.remove(2L);
        verify(orgMapper).deleteById(2L);
    }
}
