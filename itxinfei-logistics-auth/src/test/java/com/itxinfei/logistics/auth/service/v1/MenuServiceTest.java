package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.MenuForm;
import com.itxinfei.logistics.auth.common.v1.MenuVO;
import com.itxinfei.logistics.auth.common.v1.OptionVO;
import com.itxinfei.logistics.auth.common.v1.RouteDTO;
import com.itxinfei.logistics.auth.entity.SysMenu;
import com.itxinfei.logistics.auth.mapper.SysMenuMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 菜单服务单测（动态路由构建 / 硬事实 4-5）：锁死 type 语义、按钮不参与路由、
 * 授权集合的祖先保留与空集短路、treePath/组件口径（目录 Layout、外链 component 置空）。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("菜单服务")
class MenuServiceTest {

    @Mock
    private SysMenuMapper menuMapper;

    private MenuService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SysMenu.class);
    }

    @BeforeEach
    void setUp() {
        service = new MenuService(menuMapper);
    }

    // ---------- 样本 ----------

    private SysMenu menu(Long id, Long parentId, String type, String name) {
        SysMenu m = new SysMenu();
        m.setId(id);
        m.setParentId(parentId);
        m.setType(type);
        m.setName(name);
        m.setStatus(1);
        m.setVisible(1);
        m.setSortValue(id == null ? 1 : id.intValue());
        return m;
    }

    /** 目录(1) → 菜单(2,perm=sys:order:list) → 按钮(3) ；另有外链(4) */
    private List<SysMenu> sample() {
        List<SysMenu> all = new ArrayList<>();
        SysMenu dir = menu(1L, 0L, "C", "订单管理");
        dir.setRouteName("Order");
        dir.setPath("/order");
        dir.setComponent("");
        dir.setRedirect("/order/list");
        all.add(dir);
        SysMenu page = menu(2L, 1L, "M", "订单列表");
        page.setRouteName("OrderList");
        page.setPath("/order/list");
        page.setComponent("order/index");
        page.setPerm("sys:order:list");
        page.setIcon("table");
        page.setKeepAlive(0);
        all.add(page);
        SysMenu btn = menu(3L, 2L, "B", "新增");
        btn.setPerm("sys:order:add");
        all.add(btn);
        SysMenu link = menu(4L, 0L, "E", "帮助中心");
        link.setRouteName("Help");
        link.setPath("https://help.example.com");
        link.setExternalUrl("https://help.example.com");
        all.add(link);
        return all;
    }

    // ---------- 树 / VO ----------

    @Test
    @DisplayName("voTree：字段映射正确（routePath=path、scope=平台），并递归 children")
    void testVoTreeMapsFields() {
        when(menuMapper.selectList(any())).thenReturn(sample());

        List<MenuVO> tree = service.voTree(null, false);

        assertEquals(2, tree.size());
        MenuVO dir = tree.stream().filter(v -> v.getName().equals("订单管理")).findFirst().orElseThrow();
        assertEquals("1", dir.getId());
        assertEquals("0", dir.getParentId(), "根级 parentId 归一为 0");
        assertEquals(1, dir.getScope());
        MenuVO page = dir.getChildren().get(0);
        assertEquals("/order/list", page.getPath());
        assertEquals("/order/list", page.getRoutePath(), "前端两字段同源，后端取 path");
    }

    @Test
    @DisplayName("voTree：includeButtons=true 时按钮出现在树中")
    void testVoTreeIncludesButtons() {
        when(menuMapper.selectList(any())).thenReturn(sample());
        MenuVO dir = service.voTree(null, true).stream()
                .filter(v -> v.getName().equals("订单管理")).findFirst().orElseThrow();
        MenuVO page = dir.getChildren().get(0);
        assertEquals(1, page.getChildren().size(), "按钮应挂在菜单下");
        assertEquals("sys:order:add", page.getChildren().get(0).getPerm());
    }

    @Test
    @DisplayName("options：status=1 过滤由 SQL 承担，内存组树返回选项树")
    void testOptions() {
        when(menuMapper.selectList(any())).thenReturn(sample());
        List<OptionVO> opts = service.options(List.of("C", "M"));
        assertEquals(2, opts.size());
        assertEquals("订单管理", opts.get(0).getLabel());
        assertEquals(1, opts.get(0).getChildren().size());
    }

    @Test
    @DisplayName("formData：不存在报业务异常；存在返回对应 VO")
    void testFormData() {
        when(menuMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.formData(9L)).getMessage()
                .contains("菜单不存在"));

        when(menuMapper.selectById(2L)).thenReturn(sample().get(1));
        when(menuMapper.selectList(any())).thenReturn(sample());
        MenuVO v = service.formData(2L);
        assertNotNull(v);
        assertEquals("订单列表", v.getName());
    }

    // ---------- 表单 -> 实体 ----------

    @Test
    @DisplayName("saveForm：path 优先于 routePath；parentId 空白归一为 0；可见性缺省显示")
    void testSaveFormNormalization() {
        doAnswer(inv -> {
            ((SysMenu) inv.getArgument(0)).setId(10L);
            return 1;
        }).when(menuMapper).insert(any(SysMenu.class));

        MenuForm f = new MenuForm();
        f.setType("M");
        f.setName("新菜单");
        f.setParentId("  ");
        f.setPath("/new");
        f.setRoutePath("/ignored");

        Long id = service.saveForm(f);

        assertEquals(10L, id);
        var captor = org.mockito.ArgumentCaptor.forClass(SysMenu.class);
        verify(menuMapper).insert(captor.capture());
        SysMenu saved = captor.getValue();
        assertEquals("/new", saved.getPath(), "path 非空时优先");
        assertEquals(0L, saved.getParentId());
        assertEquals(1, saved.getVisible());
        assertEquals(1, saved.getStatus());
    }

    @Test
    @DisplayName("saveForm：path 为空时回落 routePath")
    void testSaveFormFallsBackToRoutePath() {
        doAnswer(inv -> {
            ((SysMenu) inv.getArgument(0)).setId(11L);
            return 1;
        }).when(menuMapper).insert(any(SysMenu.class));
        MenuForm f = new MenuForm();
        f.setType("M");
        f.setName("菜单");
        f.setRoutePath("/fallback");
        service.saveForm(f);
        var captor = org.mockito.ArgumentCaptor.forClass(SysMenu.class);
        verify(menuMapper).insert(captor.capture());
        assertEquals("/fallback", captor.getValue().getPath());
    }

    @Test
    @DisplayName("saveForm：keepAlive 支持 Boolean 与字符串两种入参")
    void testKeepAliveParsing() {
        doAnswer(inv -> {
            ((SysMenu) inv.getArgument(0)).setId(12L);
            return 1;
        }).when(menuMapper).insert(any(SysMenu.class));

        MenuForm boolForm = new MenuForm();
        boolForm.setType("M");
        boolForm.setName("布尔缓存");
        boolForm.setKeepAlive(Boolean.FALSE);
        service.saveForm(boolForm);

        MenuForm strForm = new MenuForm();
        strForm.setType("M");
        strForm.setName("字符串缓存");
        strForm.setKeepAlive("false");
        service.saveForm(strForm);

        var captor = org.mockito.ArgumentCaptor.forClass(SysMenu.class);
        verify(menuMapper, times(2)).insert(captor.capture());
        assertEquals(0, captor.getAllValues().get(0).getKeepAlive());
        assertEquals(0, captor.getAllValues().get(1).getKeepAlive());
    }

    // ---------- 动态路由 ----------

    @Test
    @DisplayName("buildRoutes：null 授权＝不限制，目录→Layout、外链→component 置空、隐藏页 hidden=true")
    void testBuildRoutesNoLimit() {
        when(menuMapper.selectList(any())).thenReturn(sample());

        List<RouteDTO> routes = service.buildRoutes(null);

        assertEquals(2, routes.size());
        RouteDTO dir = routes.stream().filter(r -> "/order".equals(r.getPath())).findFirst().orElseThrow();
        assertEquals("Layout", dir.getComponent(), "目录组件固定 Layout");
        assertEquals("Order", dir.getName());
        assertEquals("/order/list", dir.getRedirect());
        assertFalse(dir.getMeta().getHidden());
        RouteDTO page = dir.getChildren().get(0);
        assertEquals("order/index", page.getComponent());
        assertFalse(page.getMeta().getKeepAlive(), "keepAlive=0 应显式不缓存");
        RouteDTO link = routes.stream().filter(r -> "帮助中心".equals(r.getMeta().getTitle())).findFirst().orElseThrow();
        assertNull(link.getComponent(), "外链 component 置空");
        assertEquals("https://help.example.com", link.getMeta().getExternalUrl());
    }

    @Test
    @DisplayName("buildRoutes：空授权集合短路为空列表")
    void testBuildRoutesEmptyAuthorization() {
        when(menuMapper.selectList(any())).thenReturn(sample());
        List<RouteDTO> routes = service.buildRoutes(List.of());
        assertTrue(routes.isEmpty());
        verify(menuMapper, times(1)).selectList(any());
    }

    @Test
    @DisplayName("buildRoutes：授权按钮时保留其父菜单及祖先目录")
    void testBuildRoutesKeepsAncestors() {
        List<SysMenu> btnOnly = new ArrayList<>();
        btnOnly.add(sample().stream().filter(m -> "B".equals(m.getType())).findFirst().orElseThrow());
        // 第一次 loadRouters(1)，第二次按授权 id 反查
        when(menuMapper.selectList(any()))
                .thenReturn(sample())
                .thenReturn(btnOnly); // 按钮 id=3

        List<RouteDTO> routes = service.buildRoutes(List.of(3L));

        assertEquals(1, routes.size(), "只剩目录");
        RouteDTO dir = routes.get(0);
        assertEquals("订单管理", dir.getMeta().getTitle());
        assertEquals(1, dir.getChildren().size(), "父菜单被保留");
        assertEquals("订单列表", dir.getChildren().get(0).getMeta().getTitle());
    }

    // ---------- 增删改校验 ----------

    @Test
    @DisplayName("save：类型缺失拒绝；按钮必须带权限标识且挂在菜单下")
    void testSaveValidates() {
        SysMenu noType = menu(null, 0L, null, "x");
        assertTrue(assertThrows(BizException.class, () -> service.save(noType)).getMessage()
                .contains("菜单类型不能为空"));

        SysMenu btnNoPerm = menu(null, 1L, "B", "按钮");
        assertTrue(assertThrows(BizException.class, () -> service.save(btnNoPerm)).getMessage()
                .contains("按钮权限标识不能为空"));

        SysMenu btnNoParent = menu(null, 0L, "B", "按钮");
        btnNoParent.setPerm("sys:x");
        assertTrue(assertThrows(BizException.class, () -> service.save(btnNoParent)).getMessage()
                .contains("按钮必须挂在某个菜单下"));

        SysMenu noName = menu(null, 0L, "M", " ");
        assertTrue(assertThrows(BizException.class, () -> service.save(noName)).getMessage()
                .contains("菜单名称不能为空"));
        verify(menuMapper, never()).insert(any(SysMenu.class));
    }

    @Test
    @DisplayName("update：缺 ID、记录不存在、自为父分别拒绝；正常更新")
    void testUpdateGuards() {
        SysMenu noId = menu(null, 0L, "M", "名");
        assertTrue(assertThrows(BizException.class, () -> service.update(noId)).getMessage()
                .contains("缺少菜单ID"));

        when(menuMapper.selectById(9L)).thenReturn(null);
        SysMenu notFound = menu(9L, 0L, "M", "名");
        assertTrue(assertThrows(BizException.class, () -> service.update(notFound)).getMessage()
                .contains("菜单不存在"));

        SysMenu self = menu(1L, 1L, "M", "名");
        when(menuMapper.selectById(1L)).thenReturn(self);
        assertTrue(assertThrows(BizException.class, () -> service.update(self)).getMessage()
                .contains("上级菜单不能选择自己"));

        SysMenu exist = menu(2L, 1L, "M", "旧名");
        when(menuMapper.selectById(2L)).thenReturn(exist);
        SysMenu form = menu(2L, 1L, "M", "新名");
        service.update(form);
        verify(menuMapper).updateById(form);
    }

    @Test
    @DisplayName("delete：有子项拒绝；无子项删除")
    void testDeleteGuardsChildren() {
        when(menuMapper.selectCount(any())).thenReturn(2L);
        assertTrue(assertThrows(BizException.class, () -> service.delete(1L)).getMessage()
                .contains("存在子菜单或按钮"));

        when(menuMapper.selectCount(any())).thenReturn(0L);
        service.delete(5L);
        verify(menuMapper).deleteById(5L);
    }
}
