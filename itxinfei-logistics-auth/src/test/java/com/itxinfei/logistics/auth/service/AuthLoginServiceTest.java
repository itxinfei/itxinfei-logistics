package com.itxinfei.logistics.auth.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.config.MybatisPlusConfigure;
import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import com.itxinfei.logistics.auth.dto.LoginDTO;
import com.itxinfei.logistics.auth.dto.LoginParamDTO;
import com.itxinfei.logistics.auth.entity.AuthTenant;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.mapper.AuthTenantMapper;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * AuthLoginService 单测：登录编排的顺序与拒绝口径（锁定→验证码→租户→账号密码→状态/机构→签发）。
 * Sa-Token 为静态工具，用 MockedStatic 拦截；不启 Spring 容器。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("账号登录编排")
class AuthLoginServiceTest {

    private static final String IP = "127.0.0.1";
    private static final String FAIL_KEY = "xinfei:login:fail:xinfei:driver04:" + IP;

    @Mock
    private CaptchaService captchaService;
    @Mock
    private AuthTenantMapper tenantMapper;
    @Mock
    private AuthUserMapper userMapper;
    @Mock
    private CoreOrgMapper orgMapper;
    @Mock
    private StpInterfaceImpl stpInterface;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private Environment environment;
    @Mock
    private ValueOperations<String, String> valueOps;

    private AuthLoginService service;

    @BeforeEach
    void setUp() {
        lenient().when(environment.acceptsProfiles(any(Profiles.class))).thenReturn(false);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(valueOps.get(FAIL_KEY)).thenReturn(null);
        service = new AuthLoginService(captchaService, tenantMapper, userMapper, orgMapper,
                stpInterface, redisTemplate, environment);
        ReflectionTestUtils.setField(service, "maxLoginFail", 5);
        ReflectionTestUtils.setField(service, "lockSeconds", 1800L);
    }

    // ---------- 夹具 ----------

    private LoginParamDTO param(String account, String password) {
        LoginParamDTO p = new LoginParamDTO();
        p.setTenantCode("xinfei");
        p.setAccount(account);
        p.setPassword(password);
        p.setKey("cap-key");
        p.setCode("1234");
        return p;
    }

    private AuthTenant enabledTenant() {
        AuthTenant t = new AuthTenant();
        t.setId(9L);
        t.setCode("xinfei");
        t.setName("心飞物流");
        t.setStatus(1);
        return t;
    }

    private AuthUser enabledUser() {
        AuthUser u = new AuthUser();
        u.setId(100L);
        u.setTenantId(9L);
        u.setAccount("driver04");
        u.setName("张司机");
        u.setStatus(1);
        u.setAvatar("avatar.png");
        u.setPassword(new BCryptPasswordEncoder().encode("123456"));
        return u;
    }

    /** 前置放行：租户启用、无锁定记录。 */
    private void givenTenantAndNoLock() {
        when(tenantMapper.selectOne(any())).thenReturn(enabledTenant());
    }

    // ---------- 一、前置校验顺序 ----------

    @Test
    @DisplayName("失败达上限：先于验证码/账号查询锁定，不再触下游")
    void testLockedAccountRejectedFirst() {
        when(valueOps.get(FAIL_KEY)).thenReturn("5");

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "whatever"), IP));
        assertTrue(ex.getMessage().contains("临时锁定"), "message=" + ex.getMessage());
        verifyNoInteractions(captchaService);
        verify(userMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("锁定检查读的是 租户+账号+IP 维度键，未达上限可继续")
    void testBelowLockThresholdStillPassesLockCheck() {
        when(valueOps.get(FAIL_KEY)).thenReturn("2");
        givenTenantAndNoLock();
        when(userMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "whatever"), IP));
        assertEquals("账号或密码错误", ex.getMessage());
    }

    @Test
    @DisplayName("dev profile 跳过锁定与失败计数")
    void testDevProfileSkipsLockAndCounter() {
        when(environment.acceptsProfiles(any(Profiles.class))).thenReturn(true);
        givenTenantAndNoLock();
        when(userMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "whatever"), IP));
        assertEquals("账号或密码错误", ex.getMessage());
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    @DisplayName("验证码失败原样透出，不进入账号查询")
    void testCaptchaFailurePropagates() {
        org.mockito.Mockito.doThrow(BizException.validFail("验证码不正确"))
                .when(captchaService).verify(anyString(), anyString());

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertEquals("验证码不正确", ex.getMessage());
        verify(tenantMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("租户不存在或停用统一报编码错误")
    void testTenantMissingOrDisabled() {
        when(tenantMapper.selectOne(any())).thenReturn(null);
        BizException missing = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertTrue(missing.getMessage().contains("企业编码"));

        AuthTenant disabled = enabledTenant();
        disabled.setStatus(0);
        when(tenantMapper.selectOne(any())).thenReturn(disabled);
        BizException disabledEx = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertTrue(disabledEx.getMessage().contains("企业编码"));
    }

    @Test
    @DisplayName("租户到期拒绝登录")
    void testTenantExpired() {
        AuthTenant expired = enabledTenant();
        expired.setExpireTime(LocalDateTime.now().minusDays(1));
        when(tenantMapper.selectOne(any())).thenReturn(expired);

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertTrue(ex.getMessage().contains("企业服务已到期"));
    }

    // ---------- 二、账号密码 ----------

    @Test
    @DisplayName("账号不存在与密码错误返回同一文案，并累计失败次数")
    void testUnknownUserAndWrongPasswordShareMessage() {
        givenTenantAndNoLock();
        when(userMapper.selectOne(any())).thenReturn(null);
        when(valueOps.increment(anyString())).thenReturn(1L);

        BizException noUser = assertThrows(BizException.class,
                () -> service.login(param("nobody", "123456"), IP));
        assertEquals("账号或密码错误", noUser.getMessage());

        when(userMapper.selectOne(any())).thenReturn(enabledUser());
        BizException wrongPwd = assertThrows(BizException.class,
                () -> service.login(param("driver04", "bad-password"), IP));
        assertEquals("账号或密码错误", wrongPwd.getMessage());

        verify(valueOps, atLeastOnce()).increment(anyString());
        verify(redisTemplate, atLeastOnce()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("账号被禁用拒绝登录")
    void testDisabledUser() {
        givenTenantAndNoLock();
        AuthUser u = enabledUser();
        u.setStatus(0);
        when(userMapper.selectOne(any())).thenReturn(u);

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertTrue(ex.getMessage().contains("已被禁用"));
    }

    @Test
    @DisplayName("所属机构停用拒绝登录；orgId 为空时跳过机构查询")
    void testOrgDisabledRejectsAndNullOrgSkips() {
        givenTenantAndNoLock();
        AuthUser withOrg = enabledUser();
        withOrg.setOrgId(5L);
        when(userMapper.selectOne(any())).thenReturn(withOrg);
        CoreOrg org = new CoreOrg();
        org.setStatus(0);
        when(orgMapper.selectById(5L)).thenReturn(org);

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertTrue(ex.getMessage().contains("所属机构已停用"));

        AuthUser noOrg = enabledUser();
        when(userMapper.selectOne(any())).thenReturn(noOrg);
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            SaSession session = mock(SaSession.class);
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            stp.when(StpUtil::getTokenValue).thenReturn("tok");
            when(stpInterface.getRoleList(anyLong(), any())).thenReturn(List.of("R"));
            when(stpInterface.getPermissionList(anyLong(), any())).thenReturn(List.of("*"));

            service.login(param("driver04", "123456"), IP);
        }
        // orgId 为空的第二次登录不得再触发机构查询；全程仅首段的 selectById(5L)
        verify(orgMapper, times(1)).selectById(5L);
    }

    @Test
    @DisplayName("密码超过有效期拒绝登录")
    void testPasswordExpired() {
        givenTenantAndNoLock();
        AuthUser u = enabledUser();
        u.setPasswordExpireTime(LocalDateTime.now().minusDays(1));
        when(userMapper.selectOne(any())).thenReturn(u);

        BizException ex = assertThrows(BizException.class,
                () -> service.login(param("driver04", "123456"), IP));
        assertTrue(ex.getMessage().contains("密码已过期"));
    }

    // ---------- 三、成功签发 ----------

    @Test
    @DisplayName("成功登录：写入会话身份/角色权限、清理失败计数、更新最后登录时间")
    void testLoginSuccessWritesSessionAndClearsState() {
        givenTenantAndNoLock();
        AuthUser u = enabledUser();
        u.setOrgId(5L);
        u.setStationId(3L);
        when(userMapper.selectOne(any())).thenReturn(u);
        CoreOrg org = new CoreOrg();
        org.setStatus(1);
        when(orgMapper.selectById(5L)).thenReturn(org);
        when(stpInterface.getRoleList(100L, null)).thenReturn(List.of("DRIVER"));
        when(stpInterface.getPermissionList(100L, null)).thenReturn(List.of("order:view"));

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            SaSession session = mock(SaSession.class);
            stp.when(StpUtil::getTokenSession).thenReturn(session);
            stp.when(StpUtil::getTokenValue).thenReturn("tok-123");

            LoginDTO dto = service.login(param("driver04", "123456"), IP);

            assertEquals("tok-123", dto.getToken());
            assertEquals(100L, dto.getUserId());
            assertEquals("driver04", dto.getAccount());
            assertEquals("张司机", dto.getName());
            assertEquals(9L, dto.getTenantId());
            assertEquals(5L, dto.getOrgId());

            verify(session).set(MybatisPlusConfigure.SESSION_TENANT_ID, 9L);
            verify(session).set("tenantCode", "xinfei");
            verify(session).set("account", "driver04");
            verify(session).set("name", "张司机");
            verify(session).set("orgId", 5L);
            verify(session).set("stationId", 3L);
            verify(session).set("roles", List.of("DRIVER"));
            verify(session).set("perms", List.of("order:view"));

            ArgumentCaptor<AuthUser> update = ArgumentCaptor.forClass(AuthUser.class);
            verify(userMapper).updateById(update.capture());
            assertNotNull(update.getValue().getLastLoginTime(), "应刷新最后登录时间");
            verify(redisTemplate).delete(FAIL_KEY);
        }
    }

    @Test
    @DisplayName("登出调用 StpUtil.logout")
    void testLogout() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            service.logout();
            stp.verify(StpUtil::logout);
        }
    }
}
