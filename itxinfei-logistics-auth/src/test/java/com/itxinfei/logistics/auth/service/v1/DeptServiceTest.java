package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.DeptForm;
import com.itxinfei.logistics.auth.common.v1.DeptVO;
import com.itxinfei.logistics.auth.common.v1.OptionVO;
import com.itxinfei.logistics.auth.entity.SysDept;
import com.itxinfei.logistics.auth.mapper.SysDeptMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 部门服务单测：内存组树、treePath 维护、防成环校验、删除前置检查。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("部门服务")
class DeptServiceTest {

    @Mock
    private SysDeptMapper deptMapper;

    private DeptService service;

    /** lambdaQuery/lambdaUpdate 需实体表单元数据，纯单测环境手动注册（与 work 模块既有单测同法） */
    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SysDept.class);
    }

    @BeforeEach
    void setUp() {
        service = new DeptService(deptMapper);
    }

    private SysDept dept(Long id, Long parentId, String name, int sort) {
        SysDept d = new SysDept();
        d.setId(id);
        d.setParentId(parentId);
        d.setName(name);
        d.setCode("D" + id);
        d.setSort(sort);
        d.setStatus(1);
        return d;
    }

    /** 三层样本：总部(1) → 华南(2) → 深圳(3)，另有独立分支(4) */
    private List<SysDept> threeLevels() {
        List<SysDept> all = new ArrayList<>();
        all.add(dept(1L, 0L, "总部", 1));
        all.add(dept(2L, 1L, "华南", 2));
        all.add(dept(3L, 2L, "深圳", 3));
        all.add(dept(4L, 0L, "华北", 4));
        return all;
    }

    // ---------- tree / options ----------

    @Test
    @DisplayName("tree：按父子关系组树并保留层级")
    void testTreeBuildsHierarchy() {
        when(deptMapper.selectList(any())).thenReturn(threeLevels());

        List<DeptVO> tree = service.tree(null, null);

        assertEquals(2, tree.size(), "根级应为 总部/华北");
        DeptVO hq = tree.stream().filter(v -> v.getName().equals("总部")).findFirst().orElseThrow();
        assertEquals(1, hq.getChildren().size());
        DeptVO hn = hq.getChildren().get(0);
        assertEquals("华南", hn.getName());
        assertEquals(1, hn.getChildren().size());
        assertEquals("深圳", hn.getChildren().get(0).getName());
    }

    @Test
    @DisplayName("tree：父节点不在结果集中时该节点提升为根")
    void testTreePromotesOrphanToRoot() {
        List<SysDept> all = new ArrayList<>();
        // 关键字过滤后只剩叶子，其父被过滤掉
        all.add(dept(3L, 2L, "深圳", 3));
        when(deptMapper.selectList(any())).thenReturn(all);

        List<DeptVO> tree = service.tree("深圳", null);

        assertEquals(1, tree.size());
        assertEquals("深圳", tree.get(0).getName());
    }

    @Test
    @DisplayName("options：仅启用项组树")
    void testOptionsOnlyEnabled() {
        // 模拟 SQL 已过滤 status=1 后的数据：总部/华北在根级，无子节点
        List<SysDept> enabledOnly = new ArrayList<>();
        enabledOnly.add(dept(1L, 0L, "总部", 1));
        enabledOnly.add(dept(4L, 0L, "华北", 2));
        when(deptMapper.selectList(any())).thenReturn(enabledOnly);

        List<OptionVO> options = service.options();

        assertEquals(2, options.size());
        assertEquals("总部", options.get(0).getLabel());
        assertEquals("华北", options.get(1).getLabel());
        assertTrue(options.get(0).getChildren().isEmpty());
    }

    // ---------- form ----------

    @Test
    @DisplayName("form：不存在报错；parentId 为空按根处理")
    void testForm() {
        when(deptMapper.selectById(9L)).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.form(9L));
        assertEquals("部门不存在", ex.getMessage());

        SysDept d = dept(1L, 0L, "总部", 1);
        when(deptMapper.selectById(1L)).thenReturn(d);
        DeptForm f = service.form(1L);
        assertEquals("1", f.getId());
        assertEquals("0", f.getParentId());
        assertEquals("总部", f.getName());
    }

    // ---------- create ----------

    @Test
    @DisplayName("create：名称为空拒绝")
    void testCreateRejectsBlankName() {
        DeptForm f = new DeptForm();
        f.setName(" ");
        assertTrue(assertThrows(BizException.class, () -> service.create(f)).getMessage()
                .contains("部门名称不能为空"));
    }

    @Test
    @DisplayName("create：写入基础字段并回填自身到 treePath")
    void testCreateFillsTreePath() {
        doAnswer(inv -> {
            SysDept d = inv.getArgument(0);
            d.setId(50L);
            return 1;
        }).when(deptMapper).insert(any(SysDept.class));

        DeptForm f = new DeptForm();
        f.setName("  新部门  ");
        f.setParentId("abc"); // 非法回落为根
        f.setSort(null);      // 默认 1
        f.setStatus(null);    // 默认启用

        Long id = service.create(f);

        assertEquals(50L, id);
        ArgumentCaptor<SysDept> captor = ArgumentCaptor.forClass(SysDept.class);
        verify(deptMapper).insert(captor.capture());
        SysDept saved = captor.getValue();
        assertEquals("新部门", saved.getName());
        assertEquals(0L, saved.getParentId(), "非数字 parentId 回落为根");
        assertEquals(1, saved.getSort());
        assertEquals(1, saved.getStatus());
        assertEquals("0,", saved.getTreePath());
        verify(deptMapper).update(any(), any());
    }

    @Test
    @DisplayName("create：挂在非根父级下时用父级路径做前缀")
    void testCreateUnderParentUsesParentPath() {
        doAnswer(inv -> {
            SysDept d = inv.getArgument(0);
            d.setId(51L);
            return 1;
        }).when(deptMapper).insert(any(SysDept.class));

        SysDept parent = dept(2L, 1L, "华南", 2);
        parent.setTreePath("0,1,2,");
        when(deptMapper.selectById(2L)).thenReturn(parent);

        DeptForm f = new DeptForm();
        f.setName("深圳");
        f.setParentId("2");

        service.create(f);

        ArgumentCaptor<SysDept> captor = ArgumentCaptor.forClass(SysDept.class);
        verify(deptMapper).insert(captor.capture());
        assertEquals("0,1,2,", captor.getValue().getTreePath(), "前缀取父级 treePath");
    }

    // ---------- update ----------

    @Test
    @DisplayName("update：不能把上级设为自身")
    void testUpdateRejectsSelfAsParent() {
        SysDept exist = dept(1L, 0L, "总部", 1);
        when(deptMapper.selectById(1L)).thenReturn(exist);

        DeptForm f = new DeptForm();
        f.setParentId("1");
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, f)).getMessage()
                .contains("不能选择自己"));
    }

    @Test
    @DisplayName("update：不能挂到自己的下级之下（防成环）")
    void testUpdateRejectsDescendantAsParent() {
        SysDept exist = dept(1L, 0L, "总部", 1);
        exist.setTreePath("0,1,");
        when(deptMapper.selectById(1L)).thenReturn(exist);

        SysDept child = dept(2L, 1L, "华南", 2);
        child.setTreePath("0,1,2,");
        when(deptMapper.selectById(2L)).thenReturn(child);

        DeptForm f = new DeptForm();
        f.setName("总部改名");
        f.setParentId("2");
        BizException ex = assertThrows(BizException.class, () -> service.update(1L, f));
        assertTrue(ex.getMessage().contains("自己的下级"), "message=" + ex.getMessage());
    }

    @Test
    @DisplayName("update：仅改名称不动父级时只 updateById")
    void testUpdateWithoutMoveOnlyUpdates() {
        SysDept exist = dept(1L, 0L, "总部", 1);
        exist.setTreePath("0,1,");
        when(deptMapper.selectById(1L)).thenReturn(exist);

        DeptForm f = new DeptForm();
        f.setParentId("0");
        f.setName("总部更名");

        service.update(1L, f);

        verify(deptMapper).updateById(exist);
        verify(deptMapper, never()).update(any(), any());
        assertEquals("总部更名", exist.getName());
    }

    @Test
    @DisplayName("update：移动父级时刷新自身与后代的 treePath 前缀")
    void testUpdateMoveRefreshesPaths() {
        SysDept exist = dept(2L, 1L, "华南", 2);
        exist.setTreePath("0,1,2,");
        when(deptMapper.selectById(2L)).thenReturn(exist);

        SysDept newParent = dept(4L, 0L, "华北", 4);
        newParent.setTreePath("0,4,");
        when(deptMapper.selectById(4L)).thenReturn(newParent);

        DeptForm f = new DeptForm();
        f.setParentId("4");
        f.setName("华南");

        service.update(2L, f);

        ArgumentCaptor<SysDept> captor = ArgumentCaptor.forClass(SysDept.class);
        verify(deptMapper).updateById(captor.capture());
        assertEquals(4L, captor.getValue().getParentId());
        // 两次 lambdaUpdate：一次自身 treePath，一次后代前缀替换
        verify(deptMapper, org.mockito.Mockito.times(2)).update(any(), any());
    }

    // ---------- delete ----------

    @Test
    @DisplayName("delete：有子部门拒绝；无子才删")
    void testDeleteGuardsChildren() {
        when(deptMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class,
                () -> service.deleteByIds(List.of(1L)));
        assertTrue(ex.getMessage().contains("存在子部门"));

        when(deptMapper.selectCount(any())).thenReturn(0L);
        service.deleteByIds(List.of(2L));
        verify(deptMapper).deleteByIds(List.of(2L));
    }
}
