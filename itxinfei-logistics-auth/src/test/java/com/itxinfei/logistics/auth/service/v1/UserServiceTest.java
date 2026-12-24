package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.OptionVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.common.v1.UserExcelRow;
import com.itxinfei.logistics.auth.common.v1.UserForm;
import com.itxinfei.logistics.auth.common.v1.UserVO;
import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.entity.CoreStation;
import com.itxinfei.logistics.auth.entity.Role;
import com.itxinfei.logistics.feign.DispatchSmsFeign;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.auth.mapper.CoreStationMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 用户服务单测（最大未覆盖面）：账号唯一、超管保护、初始/重置密码 BCrypt、个人中心、
 * 手机/邮箱绑定（dev 固定码）、短信开关降级、导入整批回滚。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("用户服务")
class UserServiceTest {

    @Mock private AuthUserMapper userMapper;
    @Mock private AuthUserRoleMapper userRoleMapper;
    @Mock private RoleMapper roleMapper;
    @Mock private CoreOrgMapper orgMapper;
    @Mock private CoreStationMapper stationMapper;
    @Mock private StpInterfaceImpl stpInterface;
    @Mock private StringRedisTemplate redis;
    @Mock private DispatchSmsFeign dispatchSmsFeign;
    /** FEAT-022：UserService 新增的可见机构范围依赖（提交 07b4b460 引入），构造器第 9 参 */
    @Mock private com.itxinfei.logistics.auth.service.internal.OrgQueryService orgQueryService;
    /** C-2：权限链缓存「事务提交后清理」执行器，构造器第 11 参 */
    @Mock private com.itxinfei.logistics.auth.service.internal.PermCacheEvictor permCacheEvictor;
    @Mock private com.itxinfei.logistics.auth.service.internal.TokenSessionRefresher tokenSessionRefresher;
    @Mock private IPage<AuthUser> page;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private UserService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AuthUser.class);
        TableInfoHelper.initTableInfo(assistant, AuthUserRole.class);
        TableInfoHelper.initTableInfo(assistant, Role.class);
        TableInfoHelper.initTableInfo(assistant, CoreOrg.class);
        TableInfoHelper.initTableInfo(assistant, CoreStation.class);
    }

    @BeforeEach
    void setUp() {
        service = new UserService(userMapper, userRoleMapper, roleMapper, orgMapper,
                stationMapper, stpInterface, redis, dispatchSmsFeign, orgQueryService,
                permCacheEvictor, tokenSessionRefresher);
        ReflectionTestUtils.setField(service, "smsCodeEnabled", false);
        // 默认按 fixed 模式跑既有用例（固定码断言）；log/channel 分支在各自用例里显式覆盖
        ReflectionTestUtils.setField(service, "smsMode", "fixed");
    }

    // ---------- 样本 ----------

    private AuthUser user(Long id, String account, String name) {
        AuthUser u = new AuthUser();
        u.setId(id);
        u.setAccount(account);
        u.setName(name);
        u.setStatus(1);
        return u;
    }

    private UserForm form(String account, String nickname) {
        UserForm f = new UserForm();
        f.setUsername(account);
        f.setNickname(nickname);
        f.setTenantId("1");
        return f;
    }

    // ---------- 选项 / 分页 / 表单 ----------

    @Test
    @DisplayName("options：仅启用用户，label 优先姓名、回落账号")
    void testOptions() {
        when(userMapper.selectList(any())).thenReturn(List.of(user(1L, "a", ""), user(2L, "b", "李四")));
        List<OptionVO> list = service.options();
        assertEquals("a", list.get(0).getLabel(), "无姓名回落账号");
        assertEquals("李四", list.get(1).getLabel());
    }

    @Test
    @DisplayName("page：透传分页并做关联增强")
    void testPageEnriches() {
        doReturn(page).when(userMapper).selectPage(any(), any());
        AuthUser u = user(1L, "a", "张三");
        u.setOrgId(10L);
        u.setStationId(20L);
        when(page.getRecords()).thenReturn(List.of(u));
        when(page.getTotal()).thenReturn(1L);
        CoreOrg org = new CoreOrg();
        org.setId(10L);
        org.setName("总部");
        CoreStation st = new CoreStation();
        st.setId(20L);
        st.setName("调度员");
        when(orgMapper.selectBatchIds(any())).thenReturn(List.of(org));
        when(stationMapper.selectBatchIds(any())).thenReturn(List.of(st));
        when(userRoleMapper.selectList(any())).thenReturn(List.of());

        PageResult<UserVO> r = service.page(1L, 10L, null, 1, null);

        assertEquals("张三", r.getList().get(0).getNickname());
        assertEquals("总部", r.getList().get(0).getDeptName());
        assertEquals("调度员", r.getList().get(0).getStationName());
    }

    @Test
    @DisplayName("formData：不存在拒绝；存在映射账号→username 并带角色")
    void testFormData() {
        when(userMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.formData(9L)).getMessage()
                .contains("用户不存在"));

        when(userMapper.selectById(1L)).thenReturn(user(1L, "acc", "张三"));
        AuthUserRole link = new AuthUserRole();
        link.setUserId(1L);
        link.setRoleId(5L);
        when(userRoleMapper.selectList(any())).thenReturn(List.of(link));

        UserForm f = service.formData(1L);
        assertEquals("acc", f.getUsername());
        assertEquals(List.of(5L), f.getRoleIds());
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("create：账号/姓名缺失、账号重复拒绝")
    void testCreateValidates() {
        assertTrue(assertThrows(BizException.class, () -> service.create(form(" ", "张"))).getMessage()
                .contains("登录账号不能为空"));
        assertTrue(assertThrows(BizException.class, () -> service.create(form("acc", " "))).getMessage()
                .contains("姓名不能为空"));

        when(userMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.create(form("acc", "张"))).getMessage()
                .contains("登录账号已存在"));
        verify(userMapper, never()).insert(any(AuthUser.class));
    }

    @Test
    @DisplayName("create：规范化写入，默认密码为 BCrypt(123456)")
    void testCreateNormalizes() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((AuthUser) inv.getArgument(0)).setId(1L);
            return 1;
        }).when(userMapper).insert(any(AuthUser.class));

        UserForm f = form("  acc  ", "  张三  ");
        f.setStatus(null);
        Long id = service.create(f);

        assertEquals(1L, id);
        ArgumentCaptor<AuthUser> captor = ArgumentCaptor.forClass(AuthUser.class);
        verify(userMapper).insert(captor.capture());
        AuthUser saved = captor.getValue();
        assertEquals("acc", saved.getAccount());
        assertEquals("张三", saved.getName());
        assertEquals(1, saved.getStatus());
        assertEquals(1L, saved.getTenantId(), "显式租户优先，不落 0");
        assertTrue(encoder.matches("123456", saved.getPassword()));
    }

    // ---------- 修改 ----------

    @Test
    @DisplayName("update：改账号查重；账号未变不查；角色全量重写")
    void testUpdate() {
        AuthUser exist = user(1L, "acc", "张三");
        when(userMapper.selectById(1L)).thenReturn(exist);
        when(userMapper.selectCount(any())).thenReturn(1L);
        UserForm changed = form("newacc", "张");
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, changed)).getMessage()
                .contains("登录账号已存在"));

        UserForm same = form("acc", "张三丰");
        same.setRoleIds(List.of(2L));
        Role r = new Role();
        r.setId(2L);
        r.setCode("OP");
        r.setStatus(1);
        when(roleMapper.selectList(any())).thenReturn(List.of(r));
        service.update(1L, same);

        verify(userMapper, times(1)).selectCount(any());
        assertEquals("张三丰", exist.getName());
        verify(userRoleMapper).delete(any());
        verify(userRoleMapper).insert(any(AuthUserRole.class));
    }

    // ---------- 密码 / 状态 / 删除 ----------

    @Test
    @DisplayName("resetPassword：过短拒绝；默认与显式密码均落 BCrypt")
    void testResetPassword() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "a", "张"));
        assertTrue(assertThrows(BizException.class, () -> service.resetPassword(1L, "123")).getMessage()
                .contains("不能少于6位"));

        service.resetPassword(1L, "  abc123  ");
        ArgumentCaptor<AuthUser> captor = ArgumentCaptor.forClass(AuthUser.class);
        verify(userMapper).updateById(captor.capture());
        assertTrue(encoder.matches("abc123", captor.getValue().getPassword()));

        service.resetPassword(1L, "");
        // 换新 captor 重新捕获全部两次调用，避开上一轮 capture 的累积
        ArgumentCaptor<AuthUser> second = ArgumentCaptor.forClass(AuthUser.class);
        verify(userMapper, times(2)).updateById(second.capture());
        assertTrue(encoder.matches("123456", second.getAllValues().get(1).getPassword()), "留空回落默认密码");
    }

    @Test
    @DisplayName("changeStatus：非法值拒绝；内置超管不可停用")
    void testChangeStatusGuards() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin", "超管"));
        assertTrue(assertThrows(BizException.class, () -> service.changeStatus(1L, 9)).getMessage()
                .contains("状态值非法"));

        when(stpInterface.isSuperAdmin(1L)).thenReturn(true);
        when(userRoleMapper.selectList(any())).thenReturn(List.of());
        assertTrue(assertThrows(BizException.class, () -> service.changeStatus(1L, 0)).getMessage()
                .contains("内置超级管理员账号不可停用"));
        verify(userMapper, never()).updateById(any(AuthUser.class));
    }

    @Test
    @DisplayName("deleteByIds：超管拒绝；正常先清角色再删用户")
    void testDelete() {
        when(stpInterface.isSuperAdmin(9L)).thenReturn(true);
        assertTrue(assertThrows(BizException.class, () -> service.deleteByIds(List.of(9L))).getMessage()
                .contains("不可删除"));

        service.deleteByIds(List.of(2L));
        verify(userRoleMapper).delete(any());
        verify(userMapper).deleteById(2L);
    }

    // ---------- 个人中心 ----------

    @Test
    @DisplayName("profile：不存在拒绝；存在返回增强 VO")
    void testProfile() {
        when(userMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.profile(9L)).getMessage()
                .contains("用户不存在"));

        when(userMapper.selectById(1L)).thenReturn(user(1L, "a", "张三"));
        when(userRoleMapper.selectList(any())).thenReturn(List.of());
        assertNotNull(service.profile(1L));
    }

    @Test
    @DisplayName("updateProfile：昵称空白不改、性别 null 不改")
    void testUpdateProfile() {
        AuthUser u = user(1L, "a", "张三");
        u.setSex(1);
        when(userMapper.selectById(1L)).thenReturn(u);
        service.updateProfile(1L, "  ", "http://a/x.png", null);
        assertEquals("张三", u.getName(), "空白昵称不覆盖");
        assertEquals(1, u.getSex(), "null 性别不覆盖");
        assertEquals("http://a/x.png", u.getAvatar());
        verify(userMapper).updateById(u);
    }

    @Test
    @DisplayName("changePassword：空/短/原密码错/与原密码相同分别拒绝，正确则更新")
    void testChangePassword() {
        AuthUser u = user(1L, "a", "张");
        u.setPassword(encoder.encode("old123"));
        when(userMapper.selectById(1L)).thenReturn(u);

        assertTrue(assertThrows(BizException.class, () -> service.changePassword(1L, "", "x123456"))
                .getMessage().contains("不能为空"));
        assertTrue(assertThrows(BizException.class, () -> service.changePassword(1L, "old123", "123"))
                .getMessage().contains("不能少于6位"));
        assertTrue(assertThrows(BizException.class, () -> service.changePassword(1L, "wrong", "new123"))
                .getMessage().contains("原密码不正确"));
        assertTrue(assertThrows(BizException.class, () -> service.changePassword(1L, "old123", "old123"))
                .getMessage().contains("不能与原密码相同"));

        service.changePassword(1L, "old123", "new123");
        ArgumentCaptor<AuthUser> captor = ArgumentCaptor.forClass(AuthUser.class);
        verify(userMapper).updateById(captor.capture());
        assertTrue(encoder.matches("new123", captor.getValue().getPassword()));
    }

    // ---------- 验证码 / 绑定 ----------

    @Test
    @DisplayName("sendMobileCode：fixed 模式返回固定码；空号/已被占用拒绝")
    void testSendMobileCode() {
        assertTrue(assertThrows(BizException.class, () -> service.sendMobileCode("  ")).getMessage()
                .contains("手机号不能为空"));
        when(userMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.sendMobileCode("13800000000")).getMessage()
                .contains("已被其他账号绑定"));

        when(userMapper.selectCount(any())).thenReturn(0L);
        assertEquals(UserService.DEV_VERIFY_CODE, service.sendMobileCode("13800000000"));
    }

    @Test
    @DisplayName("sendMobileCode：log 模式（默认）随机码落 Redis + 后台打印，不回显明文")
    void testSendMobileCodeLogMode() {
        ReflectionTestUtils.setField(service, "smsMode", "log");
        when(userMapper.selectCount(any())).thenReturn(0L);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);

        String code = service.sendMobileCode("13800000000");

        assertNull(code, "log 模式不向页面回显验证码");
        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(ops).set(eq("auth:sms-code:13800000000"), codeCaptor.capture(), any(java.time.Duration.class));
        assertTrue(codeCaptor.getValue().matches("\\d{6}"), "落 Redis 的应是 6 位随机码");
        verifyNoInteractions(dispatchSmsFeign);
    }

    @Test
    @DisplayName("sendMobileCode：channel 模式经短信通道；发送失败降级固定码且写回 Redis")
    void testSendMobileCodeWithChannel() {
        ReflectionTestUtils.setField(service, "smsMode", "channel");
        when(userMapper.selectCount(any())).thenReturn(0L);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);

        org.mockito.Mockito.doThrow(new RuntimeException("通道故障")).when(dispatchSmsFeign).send(anyString(), anyString());
        String code = service.sendMobileCode("13800000000");

        assertEquals(UserService.DEV_VERIFY_CODE, code, "发送失败应降级为固定码");
        // 降级必须把固定码写回同一 Redis 键，否则校验走 Redis 时永远对不上
        verify(ops).set(eq("auth:sms-code:13800000000"), eq(UserService.DEV_VERIFY_CODE), any(java.time.Duration.class));
    }

    @Test
    @DisplayName("bindMobile：dev 固定码通过并更新；占用校验拒绝")
    void testBindMobile() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        service.bindMobile(1L, "13800000000", "1234");
        ArgumentCaptor<AuthUser> captor = ArgumentCaptor.forClass(AuthUser.class);
        verify(userMapper).updateById(captor.capture());
        assertEquals("13800000000", captor.getValue().getMobile());

        when(userMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class,
                () -> service.bindMobile(1L, "13800000000", "1234")).getMessage().contains("已被其他账号绑定"));
    }

    @Test
    @DisplayName("unbindContact：密码错误拒绝；验证通过后显式清空对应联系方式")
    void testUnbindContact() {
        AuthUser u = user(1L, "a", "张");
        u.setPassword(encoder.encode("right1"));
        when(userMapper.selectById(1L)).thenReturn(u);

        assertTrue(assertThrows(BizException.class,
                () -> service.unbindContact(1L, "bad", true)).getMessage().contains("密码验证失败"));

        service.unbindContact(1L, "right1", true);
        verify(userMapper).update(any(), any());
    }

    // ---------- Excel 导入 ----------

    @Test
    @DisplayName("importRows：整批存在逐行错误时抛 ImportRowsException 且不落库")
    void testImportRowsRollsBackOnErrors() {
        CoreOrg org = new CoreOrg();
        org.setId(10L);
        org.setName("总部");
        when(orgMapper.selectList(any())).thenReturn(List.of(org));
        when(stationMapper.selectList(any())).thenReturn(List.of());
        when(roleMapper.selectList(any())).thenReturn(List.of());

        UserExcelRow ok = new UserExcelRow();
        ok.setUsername("a1");
        ok.setNickname("甲");
        ok.setDeptName("总部");
        UserExcelRow bad = new UserExcelRow();
        bad.setUsername("a2");
        bad.setNickname("乙");
        bad.setDeptName("不存在机构");

        var ex = assertThrows(UserService.ImportRowsException.class,
                () -> service.importRows(List.of(ok, bad)));
        assertEquals(1, ex.getResult().getInvalidCount(), "1 行无效");
        verify(userMapper, never()).insert(any(AuthUser.class));
    }
}
