package com.itxinfei.logistics.auth.service;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.WfFormData;
import com.itxinfei.logistics.auth.entity.WfFormDefinition;
import com.itxinfei.logistics.auth.mapper.RoleMenuMapper;
import com.itxinfei.logistics.auth.mapper.SysMenuMapper;
import com.itxinfei.logistics.auth.mapper.WfFormDataMapper;
import com.itxinfei.logistics.auth.mapper.WfDefinitionMapper;
import com.itxinfei.logistics.auth.mapper.WfFormDefinitionMapper;
import com.itxinfei.logistics.auth.service.v1.FormsService;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * 动态表单服务单测（《113》DoD#1）。
 *
 * <p>守住：formKey 唯一冲突 / 发布态校验（未发布不可渲染、空规则不可发布）/
 * 匿名 isPublic 总开关 / IP 限流 / 版本快照（提交写入 form_version）/ 引用保护（被流程绑定禁删）。
 * Mapper 全 mock（无 DB）；StpUtil 静态 mock 登录态。</p>
 */
@DisplayName("动态表单服务")
class FormsServiceTest {

    private WfFormDefinitionMapper definitionMapper;
    private WfFormDataMapper dataMapper;
    private WfDefinitionMapper wfDefinitionMapper;
    private SysMenuMapper menuMapper;
    private RoleMenuMapper roleMenuMapper;
    private DynamicConfigService dynamicConfig;
    private StringRedisTemplate redisTemplate;
    /** 按 Redis key 模拟 INCR 计数（每用例 setUp 清空，保证用例隔离） */
    private final Map<String, AtomicLong> rateLimitCounters = new ConcurrentHashMap<>();
    private FormsService service;
    private MockedStatic<StpUtil> stp;

    @BeforeEach
    void setUp() {
        // MyBatis-Plus lambda 列缓存：无 Spring 容器时需手动初始化（OrgServiceTest 同手法）
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WfFormData.class);
        TableInfoHelper.initTableInfo(assistant, WfFormDefinition.class);
        definitionMapper = mock(WfFormDefinitionMapper.class);
        dataMapper = mock(WfFormDataMapper.class);
        wfDefinitionMapper = mock(WfDefinitionMapper.class);
        menuMapper = mock(SysMenuMapper.class);
        roleMenuMapper = mock(RoleMenuMapper.class);
        dynamicConfig = mock(DynamicConfigService.class);
        lenient().when(dynamicConfig.getInt(any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer((InvocationOnMock inv) -> inv.getArgument(1));
        lenient().when(dynamicConfig.get(any(), any())).thenAnswer((InvocationOnMock inv) -> inv.getArgument(1));
        // Q-X62：限流计数改由 Redis 承担，测试用按 key 自增的 Answer 模拟 INCR_ENSURE_TTL 语义
        redisTemplate = mock(StringRedisTemplate.class);
        lenient().doAnswer(inv -> {
            List<?> keys = (List<?>) inv.getArgument(1);
            return rateLimitCounters.computeIfAbsent(String.valueOf(keys.get(0)), k -> new AtomicLong())
                    .incrementAndGet();
        }).when(redisTemplate).execute(
                org.mockito.ArgumentMatchers.<RedisScript<Long>>any(),
                org.mockito.ArgumentMatchers.<List<String>>any(),
                org.mockito.ArgumentMatchers.<Object>any());
        rateLimitCounters.clear();
        service = new FormsService(definitionMapper, dataMapper, wfDefinitionMapper,
                menuMapper, roleMenuMapper, dynamicConfig, redisTemplate);
        stp = mockStatic(StpUtil.class);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(1L);
    }

    @AfterEach
    void tearDown() {
        stp.close();
    }

    private static Map<String, Object> body(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static WfFormDefinition def(long id, String key, int status, Integer isPublic) {
        WfFormDefinition d = new WfFormDefinition();
        d.setId(id);
        d.setFormKey(key);
        d.setFormName("表单" + id);
        d.setFormJson("[{\"type\":\"input\",\"field\":\"f1\"}]");
        d.setOptionsJson("{}");
        d.setStatus(status);
        d.setVersion(1);
        d.setIsPublic(isPublic);
        d.setCategory("workflow");
        return d;
    }

    @Test
    @DisplayName("create：formKey 重复拒绝")
    void testCreateDuplicateKeyRejected() {
        when(definitionMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class,
                () -> service.create(body("formKey", "leave_a", "formName", "请假表单")));
        assertTrue(ex.getMessage().contains("表单标识已存在"));
    }

    @Test
    @DisplayName("create：非法 formKey 拒绝")
    void testCreateInvalidKeyRejected() {
        assertThrows(BizException.class, () -> service.create(body("formKey", "1bad", "formName", "x")));
        assertThrows(BizException.class, () -> service.create(body("formKey", "bad key", "formName", "x")));
    }

    @Test
    @DisplayName("create：合法入参写入草稿 version=1，返回 ID")
    void testCreateOk() {
        when(definitionMapper.selectCount(any())).thenReturn(0L);
        when(definitionMapper.insert(any(WfFormDefinition.class))).thenAnswer(inv -> {
            WfFormDefinition d = inv.getArgument(0);
            d.setId(100L);
            return 1;
        });
        String id = service.create(body("formKey", "leave_a", "formName", "请假表单", "category", "workflow"));
        assertEquals("100", id);
    }

    @Test
    @DisplayName("update：保存规则 version+1，formKey 不被覆盖")
    void testUpdateIncrementsVersion() {
        WfFormDefinition d = def(1L, "leave_a", 0, 0);
        when(definitionMapper.selectById(1L)).thenReturn(d);
        service.update(1L, body("formName", "新名", "formJson", "[{\"type\":\"input\"}]"));
        assertEquals(2, d.getVersion());
        assertEquals("leave_a", d.getFormKey());
        assertEquals("新名", d.getFormName());
    }

    @Test
    @DisplayName("publish：规则为空拒绝；正常发布置状态 1")
    void testPublish() {
        WfFormDefinition empty = def(2L, "empty_f", 0, 0);
        empty.setFormJson("[]");
        when(definitionMapper.selectById(2L)).thenReturn(empty);
        assertThrows(BizException.class, () -> service.publish(2L));

        WfFormDefinition ok = def(3L, "ok_f", 0, 0);
        when(definitionMapper.selectById(3L)).thenReturn(ok);
        service.publish(3L);
        assertEquals(1, ok.getStatus());
    }

    @Test
    @DisplayName("render：未发布 404；已发布返回 formJson/version")
    void testRenderRequiresPublished() {
        when(definitionMapper.selectOne(any())).thenReturn(def(4L, "draft_f", 0, 0));
        assertThrows(BizException.class, () -> service.render("draft_f"));

        when(definitionMapper.selectOne(any())).thenReturn(def(5L, "pub_f", 1, 0));
        Map<String, Object> data = service.render("pub_f");
        assertEquals("pub_f", data.get("formKey"));
        assertEquals(1, data.get("version"));
    }

    @Test
    @DisplayName("publicRender/submitPublic：isPublic=0 一律拒绝（总开关）")
    void testPublicGate() {
        when(definitionMapper.selectOne(any())).thenReturn(def(6L, "private_f", 1, 0));
        assertThrows(BizException.class, () -> service.publicRender("private_f"));
        assertThrows(BizException.class, () -> service.submitPublic("private_f", "1.2.3.4", Map.of("f1", "v")));
    }

    @Test
    @DisplayName("submit：写入版本快照 form_version=定义当前版本")
    void testSubmitSnapshotsVersion() {
        when(definitionMapper.selectOne(any())).thenReturn(def(7L, "pub_f2", 1, 0));
        WfFormDefinition d7 = def(7L, "pub_f2", 1, 0);
        d7.setVersion(3);
        when(definitionMapper.selectOne(any())).thenReturn(d7);
        service.submit("pub_f2", Map.of("f1", "v1"));
        org.mockito.Mockito.verify(dataMapper).insert(org.mockito.ArgumentMatchers.argThat((WfFormData r) ->
                r.getFormVersion() == 3 && r.getFormKey().equals("pub_f2") && r.getDataJson().contains("v1")));
    }

    @Test
    @DisplayName("submitPublic：同一 IP 超过限流阈值（默认 10 次/分）抛 429")
    void testPublicRateLimit() {
        when(definitionMapper.selectOne(any())).thenReturn(def(8L, "pub_f3", 1, 1));
        for (int i = 0; i < 10; i++) {
            service.submitPublic("pub_f3", "5.6.7.8", Map.of("f1", i));
        }
        BizException ex = assertThrows(BizException.class,
                () -> service.submitPublic("pub_f3", "5.6.7.8", Map.of("f1", "over")));
        assertEquals(429, ex.getCode());
        // 不同 IP 各自计数，互不牵连
        service.submitPublic("pub_f3", "5.6.7.9", Map.of("f1", "other-ip"));
    }

    @Test
    @DisplayName("submitPublic：限流计数 Redis 异常时 fail-closed 拒绝（防刷优先，不放行）")
    void testPublicRateLimitFailClosedOnRedisError() {
        when(definitionMapper.selectOne(any())).thenReturn(def(12L, "pub_f4", 1, 1));
        // 单独造一个「必炸」的 Redis mock 重建服务，避免同一方法上多重 stub 互相覆盖的歧义
        redisTemplate = mock(StringRedisTemplate.class);
        org.mockito.Mockito.when(redisTemplate.execute(
                        org.mockito.ArgumentMatchers.<RedisScript<Long>>any(),
                        org.mockito.ArgumentMatchers.<List<String>>any(),
                        org.mockito.ArgumentMatchers.<Object>any()))
                .thenThrow(new IllegalStateException("redis down"));
        service = new FormsService(definitionMapper, dataMapper, wfDefinitionMapper,
                menuMapper, roleMenuMapper, dynamicConfig, redisTemplate);
        BizException ex = assertThrows(BizException.class,
                () -> service.submitPublic("pub_f4", "5.6.7.8", Map.of("f1", "v")));
        assertEquals(503, ex.getCode());
        org.mockito.Mockito.verify(dataMapper, org.mockito.Mockito.never()).insert(any(WfFormData.class));
    }

    @Test
    @DisplayName("deleteByIds：被流程定义绑定 409；未绑定正常删")
    void testDeleteReferenceGuard() {
        WfFormDefinition bound = def(9L, "bound_f", 1, 0);
        when(definitionMapper.selectById(9L)).thenReturn(bound);
        when(wfDefinitionMapper.selectCount(any())).thenReturn(2L);
        BizException ex = assertThrows(BizException.class, () -> service.deleteByIds("9"));
        assertEquals(409, ex.getCode());

        WfFormDefinition free = def(10L, "free_f", 0, 0);
        when(definitionMapper.selectById(10L)).thenReturn(free);
        when(wfDefinitionMapper.selectCount(any())).thenReturn(0L);
        service.deleteByIds("10");
        org.mockito.Mockito.verify(definitionMapper).deleteById(10L);
    }

    @Test
    @DisplayName("aiGenerate：开关默认关闭时 404")
    void testAiGenerateDefaultOff() {
        when(dynamicConfig.get("form.aiGenerate.enabled", "false")).thenReturn("false");
        BizException ex = assertThrows(BizException.class, () -> service.aiGenerate("一个请假表单"));
        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("dataPage：返回分页结构")
    void testDataPage() {
        when(dataMapper.selectCount(any())).thenReturn(1L);
        WfFormData r = new WfFormData();
        r.setId(11L);
        r.setFormKey("pub_f2");
        r.setFormVersion(3);
        r.setDataJson("{\"f1\":\"v1\"}");
        when(dataMapper.selectList(any())).thenReturn(List.of(r));
        PageResult<Map<String, Object>> page = service.dataPage("pub_f2", 1, 10);
        assertEquals(1, page.getTotal());
        assertEquals("11", page.getList().get(0).get("id"));
    }
}
