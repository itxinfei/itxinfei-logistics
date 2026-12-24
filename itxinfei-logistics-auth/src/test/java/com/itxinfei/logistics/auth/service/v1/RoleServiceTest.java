package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.OptionVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.common.v1.RoleForm;
import com.itxinfei.logistics.auth.common.v1.RoleVO;
import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.Role;
import com.itxinfei.logistics.auth.entity.RoleMenu;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMenuMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 角色服务单测（硬事实 4 权限模型落点）：锁死内置角色保护（readonly=1/ADMIN 不可删、不可停用、不可改 code）、
 * 编码唯一、授权全量重写去重、删除前用户占用校验。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("角色服务")
class RoleServiceTest {

    @Mock
    private RoleMapper roleMapper;
    @Mock
    private RoleMenuMapper roleMenuMapper;
    @Mock
    private AuthUserRoleMapper userRoleMapper;
    /** C-2：权限链缓存「事务提交后清理」执行器，构造器第 4 参 */
    @Mock
    private com.itxinfei.logistics.auth.service.internal.PermCacheEvictor permCacheEvictor;
    @Mock
    private com.itxinfei.logistics.auth.service.internal.TokenSessionRefresher tokenSessionRefresher;
    @Mock
    private IPage<Role> page;

    private RoleService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Role.class);
        TableInfoHelper.initTableInfo(assistant, RoleMenu.class);
        TableInfoHelper.initTableInfo(assistant, AuthUserRole.class);
    }

    @BeforeEach
    void setUp() {
        service = new RoleService(roleMapper, roleMenuMapper, userRoleMapper,
                permCacheEvictor, tokenSessionRefresher);
    }

    // ---------- 样本 ----------

    private Role role(Long id, String code, String name) {
        Role r = new Role();
        r.setId(id);
        r.setCode(code);
        r.setName(name);
        r.setStatus(1);
        r.setReadonly(0);
        return r;
    }

    private RoleForm form(String code, String name) {
        RoleForm f = new RoleForm();
        f.setCode(code);
        f.setName(name);
        f.setStatus(1);
        f.setRemark("说明");
        return f;
    }

    // ---------- 分页 / 表单 / 选项 ----------

    @Test
    @DisplayName("page：返回 list/total 与 VO 映射")
    void testPage() {
        Role r = role(1L, "OP", "运营");
        doReturn(page).when(roleMapper).selectPage(any(), any());
        when(page.getRecords()).thenReturn(List.of(r));
        when(page.getTotal()).thenReturn(1L);

        PageResult<RoleVO> result = service.page(1L, 10L, "运");

        assertEquals(1L, result.getTotal());
        assertEquals("运营", result.getList().get(0).getName());
        assertEquals(1, result.getList().get(0).getSort(), "sort 固定为 1");
    }

    @Test
    @DisplayName("formData：不存在拒绝；存在则映射（remark←description、dataScope 固定 1）")
    void testFormData() {
        when(roleMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.formData(9L)).getMessage()
                .contains("角色不存在"));

        Role r = role(1L, "OP", "运营");
        r.setDescription("运营角色");
        when(roleMapper.selectById(1L)).thenReturn(r);

        RoleForm f = service.formData(1L);
        assertEquals("1", f.getId());
        assertEquals("运营角色", f.getRemark());
        assertEquals(1, f.getDataScope());
        assertEquals(1, f.getSort());
    }

    @Test
    @DisplayName("options/codeOptions：仅启用角色，后者 value 用编码")
    void testOptions() {
        when(roleMapper.selectList(any())).thenReturn(List.of(role(1L, "OP", "运营"), role(2L, "CS", "客服")));
        List<OptionVO> opts = service.options();
        assertEquals(2, opts.size());
        assertEquals("1", opts.get(0).getValue());

        List<OptionVO> codes = service.codeOptions();
        assertEquals("OP", codes.get(0).getValue());
        assertEquals("运营", codes.get(0).getLabel());
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("create：名称/编码缺失拒绝；编码重复拒绝")
    void testCreateValidates() {
        RoleForm noName = form("OP", " ");
        assertTrue(assertThrows(BizException.class, () -> service.create(noName)).getMessage()
                .contains("角色名称不能为空"));

        RoleForm noCode = form(" ", "运营");
        assertTrue(assertThrows(BizException.class, () -> service.create(noCode)).getMessage()
                .contains("角色编码不能为空"));

        when(roleMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.create(form("OP", "运营"))).getMessage()
                .contains("角色编码已存在"));
        verify(roleMapper, never()).insert(any(Role.class));
    }

    @Test
    @DisplayName("create：规范化写入，readonly=0，状态缺省启用")
    void testCreateNormalizes() {
        when(roleMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((Role) inv.getArgument(0)).setId(7L);
            return 1;
        }).when(roleMapper).insert(any(Role.class));

        RoleForm f = form("  OP  ", "  运营  ");
        f.setStatus(null);
        Long id = service.create(f);

        assertEquals(7L, id);
        ArgumentCaptor<Role> captor = ArgumentCaptor.forClass(Role.class);
        verify(roleMapper).insert(captor.capture());
        assertEquals("OP", captor.getValue().getCode());
        assertEquals("运营", captor.getValue().getName());
        assertEquals("说明", captor.getValue().getDescription());
        assertEquals(1, captor.getValue().getStatus());
        assertEquals(0, captor.getValue().getReadonly());
    }

    // ---------- 修改 ----------

    @Test
    @DisplayName("update：内置角色不可停用、不可改编码")
    void testUpdateBuiltinGuards() {
        Role builtin = role(1L, "ADMIN", "超管");
        builtin.setReadonly(1);
        when(roleMapper.selectById(1L)).thenReturn(builtin);

        RoleForm disable = form("ADMIN", "超管");
        disable.setStatus(0);
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, disable)).getMessage()
                .contains("内置角色不可停用"));

        RoleForm changeCode = form("ROOT", "超管");
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, changeCode)).getMessage()
                .contains("内置角色编码不可修改"));
        verify(roleMapper, never()).updateById(any(Role.class));
    }

    @Test
    @DisplayName("update：名称空白先被校验拒绝（validate 在改值之前）")
    void testUpdateRejectsBlankName() {
        Role exist = role(2L, "OP", "旧名");
        when(roleMapper.selectById(2L)).thenReturn(exist);
        assertTrue(assertThrows(BizException.class, () -> service.update(2L, form("OP", " "))).getMessage()
                .contains("角色名称不能为空"));
    }

    @Test
    @DisplayName("update：非内置可改编码与名称")
    void testUpdateNonBuiltin() {
        Role exist = role(2L, "OP", "旧名");
        when(roleMapper.selectById(2L)).thenReturn(exist);

        RoleForm f = form("NEW", "新名");
        f.setRemark("新说明");
        service.update(2L, f);

        ArgumentCaptor<Role> captor = ArgumentCaptor.forClass(Role.class);
        verify(roleMapper).updateById(captor.capture());
        assertEquals("NEW", captor.getValue().getCode());
        assertEquals("新名", captor.getValue().getName());
        assertEquals("新说明", captor.getValue().getDescription());
    }

    @Test
    @DisplayName("update：改成已存在编码时拒绝")
    void testUpdateRejectsDuplicateCode() {
        Role exist = role(2L, "OP", "运营");
        when(roleMapper.selectById(2L)).thenReturn(exist);
        when(roleMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.update(2L, form("CS", "运营"))).getMessage()
                .contains("角色编码已存在"));
    }

    // ---------- 授权 ----------

    @Test
    @DisplayName("menuIds/deptIds：不存在拒绝；部门数据权限本期固定空")
    void testMenuAndDeptIds() {
        when(roleMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.menuIds(9L)).getMessage()
                .contains("角色不存在"));
        assertTrue(assertThrows(BizException.class, () -> service.deptIds(9L)).getMessage()
                .contains("角色不存在"));

        when(roleMapper.selectById(1L)).thenReturn(role(1L, "OP", "运营"));
        when(roleMenuMapper.selectMenuIdsByRoleIds(List.of(1L))).thenReturn(List.of(2L, 3L));
        assertEquals(List.of(2L, 3L), service.menuIds(1L));
        assertTrue(service.deptIds(1L).isEmpty());
    }

    @Test
    @DisplayName("updateMenus：先清空再插入并去重；空集合只删不插")
    void testUpdateMenus() {
        when(roleMapper.selectById(1L)).thenReturn(role(1L, "OP", "运营"));

        service.updateMenus(1L, List.of(2L, 2L, 3L));
        verify(roleMenuMapper).delete(any());
        ArgumentCaptor<RoleMenu> captor = ArgumentCaptor.forClass(RoleMenu.class);
        verify(roleMenuMapper, times(2)).insert(captor.capture());
        assertEquals(1L, captor.getAllValues().get(0).getRoleId());
        assertEquals(2L, captor.getAllValues().get(0).getMenuId());
        assertEquals(3L, captor.getAllValues().get(1).getMenuId());

        service.updateMenus(1L, List.of());
        verify(roleMenuMapper, times(2)).delete(any());
        verify(roleMenuMapper, times(2)).insert(any(RoleMenu.class));
    }

    // ---------- 删除 ----------

    @Test
    @DisplayName("deleteByIds：内置/ADMIN 拒绝")
    void testDeleteRejectsBuiltin() {
        Role builtin = role(1L, "DEMO_ADMIN", "演示超管");
        builtin.setReadonly(1);
        when(roleMapper.selectById(1L)).thenReturn(builtin);
        assertTrue(assertThrows(BizException.class, () -> service.deleteByIds(List.of(1L))).getMessage()
                .contains("不可删除"));

        Role admin = role(2L, StpInterfaceImpl.SUPER_ROLE, "超管");
        when(roleMapper.selectById(2L)).thenReturn(admin);
        assertTrue(assertThrows(BizException.class, () -> service.deleteByIds(List.of(2L))).getMessage()
                .contains("不可删除"));
        verify(roleMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("deleteByIds：已分配用户拒绝；无占用则清授权并删角色")
    void testDeleteChecksUsers() {
        Role op = role(3L, "OP", "运营");
        when(roleMapper.selectById(3L)).thenReturn(op);
        when(userRoleMapper.selectCount(any())).thenReturn(2L);
        assertTrue(assertThrows(BizException.class, () -> service.deleteByIds(List.of(3L))).getMessage()
                .contains("已分配给用户"));

        when(userRoleMapper.selectCount(any())).thenReturn(0L);
        service.deleteByIds(List.of(3L));
        verify(roleMenuMapper).delete(any());
        verify(roleMapper).deleteById(3L);
    }
}
