package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.TenantCreateForm;
import com.itxinfei.logistics.auth.common.v1.TenantCreateResult;
import com.itxinfei.logistics.auth.common.v1.TenantForm;
import com.itxinfei.logistics.auth.common.v1.TenantInfo;
import com.itxinfei.logistics.auth.common.v1.TenantVO;
import com.itxinfei.logistics.auth.entity.AuthTenant;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.SysTenantMenu;
import com.itxinfei.logistics.auth.mapper.AuthTenantMapper;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.TenantMenuMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 租户服务单测（硬事实 5 租户解析链）：锁死内置租户（id=0/1）保护——不可删、不可停用、编码不可改、
 * 编辑忽略套餐与状态；新增租户初始化 ADMIN 账号（随机口令 BCrypt）；授权全量重写。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("租户服务")
class TenantServiceTest {

    @Mock
    private AuthTenantMapper tenantMapper;
    @Mock
    private TenantMenuMapper tenantMenuMapper;
    @Mock
    private AuthUserMapper userMapper;
    @Mock
    private AuthUserRoleMapper userRoleMapper;
    @Mock
    private IPage<AuthTenant> page;

    private TenantService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AuthTenant.class);
        TableInfoHelper.initTableInfo(assistant, SysTenantMenu.class);
        TableInfoHelper.initTableInfo(assistant, AuthUser.class);
        TableInfoHelper.initTableInfo(assistant, AuthUserRole.class);
    }

    @BeforeEach
    void setUp() {
        service = new TenantService(tenantMapper, tenantMenuMapper, userMapper, userRoleMapper);
    }

    // ---------- 样本 ----------

    private AuthTenant tenant(Long id, String code, String name) {
        AuthTenant t = new AuthTenant();
        t.setId(id);
        t.setCode(code);
        t.setName(name);
        t.setStatus(1);
        t.setDomain("t.example.com");
        return t;
    }

    private TenantCreateForm form(String name, String code) {
        TenantCreateForm f = new TenantCreateForm();
        f.setName(name);
        f.setCode(code);
        f.setContactName("张三");
        f.setContactEmail("a@b.com");
        f.setContactPhone("13800000000");
        f.setDomain("x.example.com");
        f.setPlanId(2L);
        f.setStatus(1);
        f.setRemark("备注");
        f.setExpireTime("2027-01-01 00:00:00");
        return f;
    }

    // ---------- 分页 / 信息 / 表单 ----------

    @Test
    @DisplayName("page：透传分页并映射 VO")
    void testPage() {
        AuthTenant t = tenant(2L, "demo", "演示租户");
        t.setCreateTime(LocalDateTime.of(2026, 12, 1, 8, 0, 0));
        doReturn(page).when(tenantMapper).selectPage(any(), any());
        when(page.getRecords()).thenReturn(List.of(t));
        when(page.getTotal()).thenReturn(1L);

        var result = service.page(1L, 10L, "演", 1);

        assertEquals(1L, result.getTotal());
        TenantVO vo = result.getList().get(0);
        assertEquals("2", vo.getId());
        assertEquals("2026-12-01 08:00:00", vo.getCreateTime());
    }

    @Test
    @DisplayName("options：仅启用租户的轻量信息")
    void testOptions() {
        when(tenantMapper.selectList(any())).thenReturn(List.of(tenant(1L, "xinfei", "心飞")));
        List<TenantInfo> list = service.options();
        assertEquals(1, list.size());
        assertEquals("心飞", list.get(0).getName());
        assertEquals("t.example.com", list.get(0).getDomain());
    }

    @Test
    @DisplayName("current：登录态异常或无用户时静默返回 null")
    void testCurrentNullWhenNoLogin() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenThrow(new RuntimeException("no login"));
            assertNull(service.current());
        }
        verify(userMapper, never()).selectById(any());
    }

    @Test
    @DisplayName("current：按登录用户所属租户返回")
    void testCurrentFromLoginUser() {
        AuthUser u = new AuthUser();
        u.setTenantId(1L);
        when(userMapper.selectById(10L)).thenReturn(u);
        when(tenantMapper.selectById(1L)).thenReturn(tenant(1L, "xinfei", "心飞"));

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(10L);
            TenantInfo info = service.current();
            assertNotNull(info);
            assertEquals(1L, info.getId());
        }
    }

    @Test
    @DisplayName("switchTenant：不存在拒绝；存在返回目标租户")
    void testSwitchTenant() {
        when(tenantMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.switchTenant(9L)).getMessage()
                .contains("租户不存在"));

        when(tenantMapper.selectById(2L)).thenReturn(tenant(2L, "demo", "演示"));
        assertEquals("演示", service.switchTenant(2L).getName());
    }

    @Test
    @DisplayName("form：不存在拒绝；存在返回全字段表单")
    void testForm() {
        when(tenantMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.form(9L)).getMessage()
                .contains("租户不存在"));

        AuthTenant t = tenant(2L, "demo", "演示");
        t.setExpireTime(LocalDateTime.of(2027, 1, 1, 0, 0, 0));
        when(tenantMapper.selectById(2L)).thenReturn(t);
        TenantForm f = service.form(2L);
        assertEquals("2027-01-01 00:00:00", f.getExpireTime());
        assertEquals("demo", f.getCode());
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("create：名称/编码缺失或重复拒绝")
    void testCreateValidates() {
        TenantCreateForm blank = new TenantCreateForm();
        blank.setName(" ");
        blank.setCode("demo");
        assertTrue(assertThrows(BizException.class, () -> service.create(blank)).getMessage()
                .contains("不能为空"));

        when(tenantMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class,
                () -> service.create(form("演示", "demo"))).getMessage()
                .contains("租户编码已存在"));
        verify(tenantMapper, never()).insert(any(AuthTenant.class));
    }

    @Test
    @DisplayName("create：初始化管理员账号并绑定 ADMIN 角色，口令为 BCrypt")
    void testCreateInitializesAdmin() {
        when(tenantMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((AuthTenant) inv.getArgument(0)).setId(7L);
            return 1;
        }).when(tenantMapper).insert(any(AuthTenant.class));
        doAnswer(inv -> {
            ((AuthUser) inv.getArgument(0)).setId(500L);
            return 1;
        }).when(userMapper).insert(any(AuthUser.class));

        TenantCreateForm f = form("演示", "demo");
        f.setAdminUsername("  boss  ");
        TenantCreateResult r = service.create(f);

        assertEquals("7", r.getTenantId());
        assertEquals("boss", r.getAdminUsername());
        assertEquals("ADMIN", r.getAdminRoleCode());
        assertEquals(10, r.getAdminInitialPassword().length());

        ArgumentCaptor<AuthUser> userCaptor = ArgumentCaptor.forClass(AuthUser.class);
        verify(userMapper).insert(userCaptor.capture());
        AuthUser saved = userCaptor.getValue();
        assertEquals(7L, saved.getTenantId());
        assertEquals("boss", saved.getAccount());
        assertTrue(new BCryptPasswordEncoder().matches(r.getAdminInitialPassword(), saved.getPassword()),
                "落库口令应为可校验的 BCrypt");

        ArgumentCaptor<AuthUserRole> urCaptor = ArgumentCaptor.forClass(AuthUserRole.class);
        verify(userRoleMapper).insert(urCaptor.capture());
        assertEquals(500L, urCaptor.getValue().getUserId());
        assertEquals(1L, urCaptor.getValue().getRoleId(), "固定绑定内置 ADMIN 角色");
    }

    @Test
    @DisplayName("create：未指定管理员名时缺省 admin_<编码>")
    void testCreateDefaultAdminName() {
        when(tenantMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((AuthTenant) inv.getArgument(0)).setId(8L);
            return 1;
        }).when(tenantMapper).insert(any(AuthTenant.class));
        doAnswer(inv -> {
            ((AuthUser) inv.getArgument(0)).setId(501L);
            return 1;
        }).when(userMapper).insert(any(AuthUser.class));

        TenantCreateResult r = service.create(form("演示", "demo"));
        assertEquals("admin_demo", r.getAdminUsername());
    }

    // ---------- 修改 / 状态 ----------

    @Test
    @DisplayName("update：内置租户不可改编码；且编辑忽略其套餐与状态")
    void testUpdateBuiltinIgnoresSensitiveFields() {
        AuthTenant builtin = tenant(1L, "xinfei", "心飞");
        when(tenantMapper.selectById(1L)).thenReturn(builtin);

        TenantForm changeCode = form("心飞", "newcode");
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, changeCode)).getMessage()
                .contains("内置租户编码不允许修改"));

        TenantForm disable = form("心飞", "xinfei");
        disable.setStatus(0);
        disable.setPlanId(9L);
        service.update(1L, disable);
        assertEquals(1, builtin.getStatus(), "内置租户状态应被忽略");
        assertNull(builtin.getPlanId(), "内置租户套餐应被忽略");
    }

    @Test
    @DisplayName("update：非内置改名改码并查重")
    void testUpdateNonBuiltin() {
        AuthTenant exist = tenant(2L, "demo", "旧名");
        when(tenantMapper.selectById(2L)).thenReturn(exist);
        when(tenantMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.update(2L, form("新名", "taken")))
                .getMessage().contains("租户编码已存在"));

        when(tenantMapper.selectCount(any())).thenReturn(0L);
        TenantForm f = form("新名", "demo2");
        f.setStatus(0);
        service.update(2L, f);
        assertEquals("demo2", exist.getCode());
        assertEquals("新名", exist.getName());
        assertEquals(0, exist.getStatus());
    }

    @Test
    @DisplayName("updateStatus：内置拒绝；非内置更新")
    void testUpdateStatusGuardsBuiltin() {
        assertTrue(assertThrows(BizException.class, () -> service.updateStatus(1L, 0)).getMessage()
                .contains("内置租户状态不允许修改"));
        verify(tenantMapper, never()).updateById(any(AuthTenant.class));

        AuthTenant t = tenant(2L, "demo", "演示");
        when(tenantMapper.selectById(2L)).thenReturn(t);
        service.updateStatus(2L, 0);
        assertEquals(0, t.getStatus());
        verify(tenantMapper).updateById(t);
    }

    // ---------- 删除 / 授权 ----------

    @Test
    @DisplayName("deleteByIds：含内置拒绝；否则删租户并清菜单授权")
    void testDelete() {
        assertTrue(assertThrows(BizException.class, () -> service.deleteByIds(List.of(2L, 0L))).getMessage()
                .contains("内置租户不允许删除"));

        service.deleteByIds(List.of(2L, 3L));
        verify(tenantMapper).deleteByIds(List.of(2L, 3L));
        verify(tenantMenuMapper, times(2)).delete(any());
    }

    @Test
    @DisplayName("getMenuIds/updateMenus：读列表；授权先清空再插入，null 只删不插")
    void testMenuGrants() {
        SysTenantMenu m1 = new SysTenantMenu();
        m1.setTenantId(2L);
        m1.setMenuId(10L);
        when(tenantMenuMapper.selectList(any())).thenReturn(List.of(m1));
        assertEquals(List.of(10L), service.getMenuIds(2L));

        service.updateMenus(2L, List.of(11L, 12L));
        verify(tenantMenuMapper).delete(any());
        ArgumentCaptor<SysTenantMenu> captor = ArgumentCaptor.forClass(SysTenantMenu.class);
        verify(tenantMenuMapper, times(2)).insert(captor.capture());
        assertEquals(11L, captor.getAllValues().get(0).getMenuId());
        assertEquals(12L, captor.getAllValues().get(1).getMenuId());

        service.updateMenus(2L, null);
        verify(tenantMenuMapper, times(2)).delete(any());
        verify(tenantMenuMapper, times(2)).insert(any(SysTenantMenu.class));
    }
}
