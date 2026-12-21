package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.auth.entity.CoreOrg;
import com.itxinfei.logistics.auth.mapper.CoreOrgMapper;
import com.itxinfei.logistics.auth.service.internal.UserQueryService;
import com.itxinfei.logistics.auth.service.v1.NotifyService;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 爆仓预警单测（K1，《107》§SPEC-4.1）：接收人解析、按租户分组绑定、幂等统计、上限截断。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("网点爆仓预警")
class OutletAlertServiceTest {

    @Mock
    private CoreOrgMapper orgMapper;
    @Mock
    private UserQueryService userQueryService;
    @Mock
    private NotifyService notifyService;

    private OutletAlertService service;

    @BeforeEach
    void setUp() {
        service = new OutletAlertService(orgMapper, userQueryService, notifyService);
        ReflectionTestUtils.setField(service, "alertRoleIds", "2,7");
        ReflectionTestUtils.setField(service, "maxPush", 500);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    private CoreOrg org(Long id, Long tenantId, String name) {
        CoreOrg o = new CoreOrg();
        o.setId(id);
        o.setTenantId(tenantId);
        o.setName(name);
        o.setCapacity(100);
        o.setCurrentStock(90);
        o.setAlertThreshold(80);
        return o;
    }

    @Test
    @DisplayName("未配置监控角色时直接跳过，不扫库")
    void testNoRoleConfiguredSkips() {
        ReflectionTestUtils.setField(service, "alertRoleIds", " ");

        Map<String, Object> stat = service.scanAndPush();

        assertEquals(0, stat.get("scanned"));
        verify(orgMapper, never()).selectAlertList();
    }

    @Test
    @DisplayName("按租户分组绑定上下文，按角色合并接收人去重后投递")
    void testGroupByTenantAndResolveRoles() {
        when(orgMapper.selectAlertList()).thenReturn(List.of(
                org(1L, 10L, "华东网点"),
                org(2L, 20L, "华南网点")));
        when(userQueryService.idsByRole(2L)).thenReturn(List.of(11L, 12L));
        when(userQueryService.idsByRole(7L)).thenReturn(List.of(13L));
        // 每个租户各 3 个接收人：pushBatch 逐人返回新增
        when(notifyService.pushBatch(any(), anyInt(), anyString(), anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenAnswer(inv -> ((java.util.Collection<?>) inv.getArgument(0)).size());

        Map<String, Object> stat = service.scanAndPush();

        assertEquals(2, stat.get("scanned"));
        assertEquals(2, stat.get("tenants"));
        assertEquals(6, stat.get("pushed"), "两租户 × 3 接收人");
        assertNull(TenantContextHolder.getTenantId(), "任务结束必须清理租户上下文，防线程复用串租户");
    }

    @Test
    @DisplayName("幂等命中计入 duplicated，不计入 pushed")
    void testDuplicateCountedSeparately() {
        when(orgMapper.selectAlertList()).thenReturn(List.of(org(1L, 10L, "华东网点")));
        when(userQueryService.idsByRole(2L)).thenReturn(List.of(11L));
        lenient().when(userQueryService.idsByRole(7L)).thenReturn(List.of());
        when(notifyService.pushBatch(any(), anyInt(), anyString(), anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenReturn(0);

        Map<String, Object> stat = service.scanAndPush();

        assertEquals(0, stat.get("pushed"));
        assertEquals(1, stat.get("duplicated"));
    }

    @Test
    @DisplayName("达到单轮上限后停止投递，剩余顺延下一轮")
    void testMaxPushTruncates() {
        ReflectionTestUtils.setField(service, "maxPush", 2);
        when(orgMapper.selectAlertList()).thenReturn(List.of(
                org(1L, 10L, "A"), org(2L, 10L, "B"), org(3L, 10L, "C")));
        when(userQueryService.idsByRole(anyLong())).thenReturn(List.of(11L));
        when(notifyService.pushBatch(any(), anyInt(), anyString(), anyLong(), anyString(), anyString(), anyString(), anyBoolean()))
                .thenReturn(1);

        Map<String, Object> stat = service.scanAndPush();

        assertEquals(2, stat.get("pushed"), "上限 2，第三个网点不再投递");
        verify(notifyService, times(2)).pushBatch(any(), anyInt(), anyString(), anyLong(),
                anyString(), anyString(), anyString(), anyBoolean());
    }
}
