package com.itxinfei.logistics.auth.config;

import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.Role;
import com.itxinfei.logistics.auth.entity.SysMenu;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMenuMapper;
import com.itxinfei.logistics.auth.mapper.SysMenuMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link StpInterfaceImpl} 单测（《65》Layer 1 · Sa-Token 权限/角色数据源）。
 *
 * <p>这是 CLAUDE.md「硬事实 4」的落点：权限模型 = sys_user_role→sys_role + sys_role_menu→sys_menu。
 * {@code @SaCheckPermission} 全走这里，取错等于越权或全员失权，所以下面这些口径必须钉死：</p>
 * <ul>
 *   <li>超管 ADMIN 忽略大小写直接放行 {@code *}，且不再查角色菜单；</li>
 *   <li>loginId 非法（null / 非数字）一律空列表，不得抛异常；</li>
 *   <li>perm 空白过滤与去重、role code 空白过滤与去重；</li>
 *   <li>{@code authorizedMenuIds} 超管返回 null（不限制）、普通用户返回空列表而非 null。</li>
 * </ul>
 */
class StpInterfaceImplTest {

    private AuthUserRoleMapper userRoleMapper;
    private RoleMapper roleMapper;
    private RoleMenuMapper roleMenuMapper;
    private SysMenuMapper menuMapper;
    private StpInterfaceImpl stp;

    @BeforeEach
    void setUp() {
        userRoleMapper = mock(AuthUserRoleMapper.class);
        roleMapper = mock(RoleMapper.class);
        roleMenuMapper = mock(RoleMenuMapper.class);
        menuMapper = mock(SysMenuMapper.class);
        stp = new StpInterfaceImpl(userRoleMapper, roleMapper, roleMenuMapper, menuMapper);
    }

    // ==================== loginId 解析 ====================

    @Test
    @DisplayName("loginId 为 null：权限与角色都返回空列表，不发查询")
    void testNullLoginIdReturnsEmpty() {
        assertTrue(stp.getPermissionList(null, "login").isEmpty());
        assertTrue(stp.getRoleList(null, "login").isEmpty());
        verify(userRoleMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("loginId 非数字：返回空列表且不抛 NumberFormatException")
    void testNonNumericLoginIdReturnsEmpty() {
        assertTrue(stp.getPermissionList("not-a-user", "login").isEmpty());
        assertTrue(stp.getRoleList("abc", "login").isEmpty());
    }

    @Test
    @DisplayName("loginId 是数字字符串：正常解析并查询")
    void testNumericStringLoginIdParsed() {
        when(userRoleMapper.selectList(any())).thenReturn(Collections.emptyList());

        assertTrue(stp.getRoleList("7", "login").isEmpty());
        verify(userRoleMapper).selectList(any());
    }

    // ==================== 无关联 ====================

    @Test
    @DisplayName("用户没有任何角色绑定：权限与角色均为空")
    void testNoUserRolesReturnsEmpty() {
        when(userRoleMapper.selectList(any())).thenReturn(Collections.emptyList());

        assertTrue(stp.getPermissionList(7L, "login").isEmpty());
        assertTrue(stp.getRoleList(7L, "login").isEmpty());
        verify(roleMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("绑定的角色全部停用（status != 1）：等同无角色")
    void testDisabledRolesIgnored() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1L), link(7L, 2L)));
        // SQL 层 eq(status,1) 由 mock 表达：返回空即视为全停用
        when(roleMapper.selectList(any())).thenReturn(Collections.emptyList());

        assertTrue(stp.getRoleList(7L, "login").isEmpty());
    }

    // ==================== 超管 ====================

    @Test
    @DisplayName("ADMIN 角色（大写）：权限返回 [\"*\"]，不再查角色菜单")
    void testSuperAdminGetsStar() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(1L, "ADMIN")));

        assertEquals(List.of("*"), stp.getPermissionList(7L, "login"));
        verify(roleMenuMapper, never()).selectMenuIdsByRoleIds(anyList());
    }

    @Test
    @DisplayName("admin 小写同样识别为超管（忽略大小写）")
    void testSuperAdminCaseInsensitive() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(1L, "admin")));

        assertEquals(List.of("*"), stp.getPermissionList(7L, "login"));
    }

    // ==================== 权限码聚合 ====================

    @Test
    @DisplayName("普通用户：授权菜单 perm 去重、过滤空白与 null")
    void testPermissionAggregationDistinctAndBlankFiltered() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 2L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "DISPATCHER")));
        when(roleMenuMapper.selectMenuIdsByRoleIds(anyList())).thenReturn(Arrays.asList(10L, 11L, 12L));
        when(menuMapper.selectList(any())).thenReturn(List.of(
                menu(10L, "order:list"),
                menu(11L, "order:add"),
                menu(12L, "order:list"),      // 重复 perm
                menu(13L, "   "),             // 空白 perm
                menu(14L, null)));            // null perm

        List<String> perms = stp.getPermissionList(7L, "login");

        assertEquals(List.of("order:list", "order:add"), perms, "应去重且剔除空白/null");
    }

    @Test
    @DisplayName("角色未授权任何菜单：权限为空且不查菜单表")
    void testNoGrantedMenusReturnsEmpty() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 2L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "DRIVER")));
        when(roleMenuMapper.selectMenuIdsByRoleIds(anyList())).thenReturn(Collections.emptyList());

        assertTrue(stp.getPermissionList(7L, "login").isEmpty());
        verify(menuMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("角色列表过滤空白 code 并去重")
    void testRoleCodesFilteredAndDistinct() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 2L), link(7L, 3L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(
                role(2L, "DRIVER"),
                role(3L, "DRIVER"),
                role(4L, "  ")));

        assertEquals(List.of("DRIVER"), stp.getRoleList(7L, "login"));
    }

    // ==================== 授权菜单 id ====================

    @Test
    @DisplayName("authorizedMenuIds：超管返回 null 表示不限制")
    void testAuthorizedMenuIdsSuperAdminNull() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(1L, "ADMIN")));

        assertNull(stp.authorizedMenuIds(7L));
    }

    @Test
    @DisplayName("authorizedMenuIds：普通用户返回授权 id 列表")
    void testAuthorizedMenuIdsNormal() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 2L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "DRIVER")));
        when(roleMenuMapper.selectMenuIdsByRoleIds(anyList())).thenReturn(List.of(1L, 2L));

        assertEquals(List.of(1L, 2L), stp.authorizedMenuIds(7L));
    }

    @Test
    @DisplayName("authorizedMenuIds：授权查询返回 null 时给空列表，不能把 null 漏给调用方")
    void testAuthorizedMenuIdsNullBecomesEmpty() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 2L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "DRIVER")));
        when(roleMenuMapper.selectMenuIdsByRoleIds(anyList())).thenReturn(null);

        List<Long> ids = stp.authorizedMenuIds(7L);
        assertNotNull(ids);
        assertTrue(ids.isEmpty());
    }

    // ==================== isSuperAdmin ====================

    @Test
    @DisplayName("isSuperAdmin：ADMIN 判定，忽略大小写；普通角色为 false")
    void testIsSuperAdmin() {
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link(7L, 1L)));
        when(roleMapper.selectList(any())).thenReturn(List.of(role(1L, "AdMiN")));
        assertTrue(stp.isSuperAdmin(7L));

        when(roleMapper.selectList(any())).thenReturn(List.of(role(2L, "DRIVER")));
        assertFalse(stp.isSuperAdmin(7L));
    }

    // ==================== 辅助 ====================

    private static AuthUserRole link(Long userId, Long roleId) {
        AuthUserRole l = new AuthUserRole();
        l.setUserId(userId);
        l.setRoleId(roleId);
        return l;
    }

    private static Role role(Long id, String code) {
        Role r = new Role();
        r.setId(id);
        r.setCode(code);
        r.setStatus(1);
        return r;
    }

    private static SysMenu menu(Long id, String perm) {
        SysMenu m = new SysMenu();
        m.setId(id);
        m.setPerm(perm);
        m.setStatus(1);
        return m;
    }
}
