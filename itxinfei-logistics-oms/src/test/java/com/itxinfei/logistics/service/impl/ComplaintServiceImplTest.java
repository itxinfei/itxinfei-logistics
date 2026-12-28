package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.DTO.ComplaintStatsDTO;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import com.itxinfei.logistics.enums.exception.ComplaintSlaPolicy;
import com.itxinfei.logistics.enums.exception.ComplaintStatus;
import com.itxinfei.logistics.mapper.OmsComplaintKpiOutboxMapper;
import com.itxinfei.logistics.mapper.OmsComplaintOrderMapper;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C19 客服工单服务单测（《86》§7.3 6 态重做）。
 *
 * <p>纯 Mockito：mapper / orderService 走 mock，状态机用真实 {@link StateTransitionValidator}，
 * 验证 6 态合法流转、SLA 分级与升级幂等、KPI outbox 落库及非法跳变拦截。</p>
 */
public class ComplaintServiceImplTest {

    private OmsComplaintOrderMapper mapper;
    private OmsComplaintKpiOutboxMapper kpiMapper;
    private IOrderService orderService;
    private ComplaintServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OmsComplaintOrder.class);
    }

    @BeforeEach
    public void setUp() {
        mapper = mock(OmsComplaintOrderMapper.class);
        kpiMapper = mock(OmsComplaintKpiOutboxMapper.class);
        orderService = mock(IOrderService.class);
        service = new ComplaintServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());
        ReflectionTestUtils.setField(service, "kpiOutboxMapper", kpiMapper);
        ReflectionTestUtils.setField(service, "deadlineDays", 7);
    }

    private ComplaintCreateDTO createDto(String type) {
        ComplaintCreateDTO dto = new ComplaintCreateDTO();
        dto.setType(type);
        dto.setTitle("司机态度差");
        dto.setDescription("派送过程中态度恶劣，请核实处理");
        dto.setOrderId(null);
        return dto;
    }

    private OmsComplaintOrder order(Integer status) {
        OmsComplaintOrder o = new OmsComplaintOrder();
        o.setId(8001L);
        o.setStatus(status);
        o.setReasonType("ATTITUDE");
        o.setOrderNo("CP8001");
        o.setFaultDirection("DRIVER");
        o.setResponsibleDriverId(555L);
        o.setCreateTime(LocalDateTime.now().minusMinutes(10));
        o.setComplaintScene("DEFAULT");
        o.setSlaDeadline(LocalDateTime.now().plusHours(1));
        o.setEscalationLevel(0);
        return o;
    }

    private void mockUpdateOk() {
        when(mapper.updateById(any(OmsComplaintOrder.class))).thenReturn(1);
    }

    // ==================== 状态机 6 态 ====================

    @Test
    @DisplayName("状态机：6 态合法流转与非法跳变")
    public void testTransitionTable() {
        StateTransitionValidator v = new StateTransitionValidator();
        assertTrue(v.validateComplaintTransition(1, 2));
        assertTrue(v.validateComplaintTransition(1, 6));
        assertTrue(v.validateComplaintTransition(2, 3));
        assertTrue(v.validateComplaintTransition(2, 6));
        assertTrue(v.validateComplaintTransition(3, 4));
        assertTrue(v.validateComplaintTransition(3, 5));
        assertTrue(v.validateComplaintTransition(4, 5));
        org.junit.jupiter.api.Assertions.assertFalse(v.validateComplaintTransition(5, 5)); // 终态不允许流转
        assertEquals(6, ComplaintStatus.values().length);
    }

    // ==================== 发起 ====================

    @Test
    @DisplayName("发起：状态=已提交、SLA场景与截止时间按策略计算、工单号回填CP前缀")
    public void testCreateSuccess() {
        when(mapper.insert(any(OmsComplaintOrder.class))).thenAnswer(inv -> {
            OmsComplaintOrder e = inv.getArgument(0);
            e.setId(8001L);
            return 1;
        });
        when(mapper.update(any(), any())).thenReturn(1);

        OmsComplaintOrder saved = service.create(createDto("ATTITUDE"), 77L);

        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).insert(captor.capture());
        OmsComplaintOrder inserted = captor.getValue();
        assertEquals(ComplaintStatus.SUBMITTED.getCode(), inserted.getStatus());
        assertEquals("ATTITUDE", inserted.getReasonType());
        assertEquals(77L, inserted.getCreateBy());
        assertNotNull(inserted.getDeadline());
        assertEquals("DEFAULT", inserted.getComplaintScene());
        assertTrue(inserted.getSlaDeadline().isAfter(LocalDateTime.now().plusMinutes(110)));
        assertTrue(saved.getOrderNo().startsWith("CP"));
    }

    @Test
    @DisplayName("发起：SLA 场景显式指定村级网点时 1 小时截止")
    public void testCreateVillageSla() {
        when(mapper.insert(any(OmsComplaintOrder.class))).thenAnswer(inv -> {
            OmsComplaintOrder e = inv.getArgument(0);
            e.setId(8002L);
            return 1;
        });
        when(mapper.update(any(), any())).thenReturn(1);
        ComplaintCreateDTO dto = createDto("DELAY");
        dto.setComplaintScene("VILLAGE_OUTLET");
        service.create(dto, 77L);
        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).insert(captor.capture());
        assertEquals("VILLAGE_OUTLET", captor.getValue().getComplaintScene());
        assertTrue(captor.getValue().getSlaDeadline().isBefore(LocalDateTime.now().plusMinutes(61)));
    }

    @Test
    @DisplayName("发起：类型非法 / 标题为空 / 描述为空 一律拒绝，不落库")
    public void testCreateGuards() {
        assertThrows(IllegalArgumentException.class, () -> service.create(createDto("NOT_A_TYPE"), 1L));
        assertThrows(IllegalArgumentException.class, () -> service.create(createDto(" "), 1L));
        ComplaintCreateDTO noTitle = createDto("ATTITUDE");
        noTitle.setTitle(" ");
        assertThrows(IllegalArgumentException.class, () -> service.create(noTitle, 1L));
        ComplaintCreateDTO noDesc = createDto("ATTITUDE");
        noDesc.setDescription(" ");
        assertThrows(IllegalArgumentException.class, () -> service.create(noDesc, 1L));
        verify(mapper, never()).insert(any(OmsComplaintOrder.class));
    }

    // ==================== 受理 → 定责 → 赔付 → 关闭 ====================

    @Test
    @DisplayName("受理：已提交→已受理，写入受理人")
    public void testAcceptFromSubmitted() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.SUBMITTED.getCode()));
        mockUpdateOk();
        service.accept(8001L, 66L);
        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(ComplaintStatus.ACCEPTED.getCode(), captor.getValue().getStatus());
        assertEquals(66L, captor.getValue().getHandlerId());
    }

    @Test
    @DisplayName("定责：已受理→已定责，定责到司机时写 driverId 与 faultDetail")
    public void testFaultFromAccepted() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.ACCEPTED.getCode()));
        mockUpdateOk();
        ComplaintProcessDTO dto = new ComplaintProcessDTO();
        dto.setResponsibleParty("DRIVER");
        dto.setResponsibleDriverId(555L);
        dto.setFaultDetail("已核实，向客户致歉并扣减该司机服务分");
        service.fault(8001L, dto, 66L);
        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        OmsComplaintOrder updated = captor.getValue();
        assertEquals(ComplaintStatus.FAULT_CONFIRMED.getCode(), updated.getStatus());
        assertEquals("DRIVER", updated.getFaultDirection());
        assertEquals(555L, updated.getResponsibleDriverId());
        assertEquals("已核实，向客户致歉并扣减该司机服务分", updated.getFaultDetail());
    }

    @Test
    @DisplayName("定责：责任方为司机但未指定 driverId → 拒绝")
    public void testFaultDriverRequiresDriverId() {
        ComplaintProcessDTO dto = new ComplaintProcessDTO();
        dto.setResponsibleParty("DRIVER");
        dto.setResponsibleDriverId(null);
        dto.setHandleResult("x");
        assertThrows(IllegalArgumentException.class, () -> service.fault(8001L, dto, 66L));
        verify(mapper, never()).updateById(any(OmsComplaintOrder.class));
    }

    @Test
    @DisplayName("赔付：已定责→已赔付，回填理赔单号")
    public void testCompensate() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.FAULT_CONFIRMED.getCode()));
        mockUpdateOk();
        ComplaintCompensateDTO dto = new ComplaintCompensateDTO();
        dto.setHandleResult("已按 EXC-01 完成赔付");
        dto.setExceptionClaimId(9001L);
        service.compensate(8001L, dto, 66L);
        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(ComplaintStatus.COMPENSATED.getCode(), captor.getValue().getStatus());
        assertEquals(9001L, captor.getValue().getExceptionClaimId());
    }

    @Test
    @DisplayName("关闭：已赔付→已关闭，写解决时间与 KPI outbox")
    public void testCloseFromCompensated() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.COMPENSATED.getCode()));
        mockUpdateOk();
        when(kpiMapper.insert(any(com.itxinfei.logistics.entity.OmsComplaintKpiOutbox.class))).thenReturn(1);
        service.close(8001L, 66L);
        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(ComplaintStatus.CLOSED.getCode(), captor.getValue().getStatus());
        assertNotNull(captor.getValue().getResolveTime());
        verify(kpiMapper).insert(any(com.itxinfei.logistics.entity.OmsComplaintKpiOutbox.class));
    }

    @Test
    @DisplayName("驳回：已受理→已驳回，原因必填")
    public void testRejectFromAccepted() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.ACCEPTED.getCode()));
        mockUpdateOk();
        ComplaintRejectDTO dto = new ComplaintRejectDTO();
        dto.setRejectReason("经核实与客户描述不符");
        service.reject(8001L, dto, 66L);
        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(ComplaintStatus.REJECTED.getCode(), captor.getValue().getStatus());
        assertEquals("经核实与客户描述不符", captor.getValue().getRejectReason());
    }

    @Test
    @DisplayName("非法跳变：已提交直接定责 / 已关闭退回 / 终态再驳回 全部拦截")
    public void testIllegalTransitionsRejected() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.SUBMITTED.getCode()));
        ComplaintProcessDTO dto = new ComplaintProcessDTO();
        dto.setResponsibleParty("STATION");
        dto.setHandleResult("结论");
        assertThrows(IllegalArgumentException.class, () -> service.fault(8001L, dto, 66L));

        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.CLOSED.getCode()));
        assertThrows(IllegalArgumentException.class, () -> service.close(8001L, 66L));

        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.REJECTED.getCode()));
        ComplaintRejectDTO rejectDto = new ComplaintRejectDTO();
        rejectDto.setRejectReason("重复驳回");
        assertThrows(IllegalArgumentException.class, () -> service.reject(8001L, rejectDto, 66L));

        verify(mapper, never()).updateById(any(OmsComplaintOrder.class));
    }

    // ==================== SLA 升级 ====================

    @Test
    @DisplayName("SLA 计算：超时 100% 为 2 级，剩余不足 50% 为 1 级")
    public void testSlaEscalationLevel() {
        LocalDateTime created = LocalDateTime.now().minusHours(1).minusMinutes(40);
        LocalDateTime deadline = created.plusHours(2);
        assertEquals(1, ComplaintSlaPolicy.computeEscalationLevel(LocalDateTime.now(), created, deadline));
        assertEquals(2, ComplaintSlaPolicy.computeEscalationLevel(LocalDateTime.now().plusHours(1), created, deadline));
    }

    @Test
    @DisplayName("SLA 监控幂等：已升级到 2 级的工单重复扫描不重复更新")
    public void testSlaMonitorIdempotent() {
        OmsComplaintOrder o = order(ComplaintStatus.ACCEPTED.getCode());
        o.setCreateTime(LocalDateTime.now().minusHours(3));
        o.setSlaDeadline(LocalDateTime.now().minusHours(1));
        o.setEscalationLevel(2);
        when(mapper.selectSlaOpenAllTenants()).thenReturn(java.util.List.of(o));
        assertEquals(0, service.runSlaMonitor().get("escalated"));
        verify(mapper, never()).updateById(any(OmsComplaintOrder.class));
    }

    @Test
    @DisplayName("stats：五指标组装与口径对账（闭环率/百分位/责任方占比/超期）")
    void testStatsAssemble() {
        when(mapper.countCreatedByMonth(any(), any())).thenReturn(List.of(
                Map.of("month", "2026-10", "cnt", 10L),
                Map.of("month", "2026-11", "cnt", 30L)));
        when(mapper.countClosedByMonth(any(), any())).thenReturn(List.of(
                Map.of("month", "2026-10", "cnt", 4L),
                Map.of("month", "2026-11", "cnt", 21L)));
        when(mapper.selectHandleMinutesPercentile(any(), any(), eq(0.5)))
                .thenReturn(List.of(Map.of("value", 90L)));
        when(mapper.selectHandleMinutesPercentile(any(), any(), eq(0.95)))
                .thenReturn(List.of(Map.of("value", 240L)));
        when(mapper.countByResponsibleParty(any(), any())).thenReturn(List.of(
                Map.of("party", "DRIVER", "cnt", 24L),
                Map.of("party", "COURIER", "cnt", 16L)));
        when(mapper.countOverdueUnprocessed()).thenReturn(List.of(Map.of("cnt", 7L)));

        ComplaintStatsDTO dto = service.stats("2026-10", "2026-11");

        assertEquals("2026-10", dto.getFromMonth());
        assertEquals("2026-11", dto.getToMonth());
        assertEquals(40L, dto.getTotalCreated());
        assertEquals(25L, dto.getClosedCount());
        assertEquals(0, new java.math.BigDecimal("62.5").compareTo(dto.getClosedRate()));
        assertEquals(90L, dto.getHandleMinutesP50());
        assertEquals(240L, dto.getHandleMinutesP95());
        // 责任方占比分母 = 区间内新建量（40），不是分组行合计
        assertEquals(2, dto.getResponsiblePartyDist().size());
        assertEquals(0, new java.math.BigDecimal("60.0").compareTo(
                dto.getResponsiblePartyDist().get(0).getRatio()));
        assertEquals(7L, dto.getOverdueUnprocessed());
        // 月度趋势覆盖区间内每个月，缺月补 0
        assertEquals(2, dto.getMonthlyTrend().size());
        assertEquals(10L, dto.getMonthlyTrend().get(0).getCreated());
        assertEquals(30L, dto.getMonthlyTrend().get(1).getCreated());
        // 百分位两次调用分别传 P50 / P95
        verify(mapper).selectHandleMinutesPercentile(any(), any(), eq(0.5));
        verify(mapper).selectHandleMinutesPercentile(any(), any(), eq(0.95));
    }

    @Test
    @DisplayName("stats：起始月晚于结束月抛 IllegalArgumentException")
    void testStatsRejectReversedRange() {
        assertThrows(IllegalArgumentException.class, () -> service.stats("2026-12", "2026-10"));
    }

    @Test
    @DisplayName("stats：区间无数据时闭环率/占比为 0，百分位为 null，不除零不抛异常")
    void testStatsEmptyScopeNoDivideByZero() {
        when(mapper.countCreatedByMonth(any(), any())).thenReturn(List.of());
        when(mapper.countClosedByMonth(any(), any())).thenReturn(List.of());
        when(mapper.selectHandleMinutesPercentile(any(), any(), anyDouble())).thenReturn(List.of());
        when(mapper.countByResponsibleParty(any(), any())).thenReturn(List.of());
        when(mapper.countOverdueUnprocessed()).thenReturn(List.of());

        ComplaintStatsDTO dto = service.stats("2026-02", "2026-02");

        assertEquals(0L, dto.getTotalCreated());
        assertEquals(0, java.math.BigDecimal.ZERO.compareTo(dto.getClosedRate()));
        assertNull(dto.getHandleMinutesP50());
        assertNull(dto.getHandleMinutesP95());
        assertTrue(dto.getResponsiblePartyDist().isEmpty());
        assertEquals(0L, dto.getOverdueUnprocessed());
    }

    @Test
    @DisplayName("stats：月份格式非法抛 IllegalArgumentException")
    void testStatsBadMonthFormat() {
        assertThrows(IllegalArgumentException.class, () -> service.stats("2026/10", null));
    }

    @Test
    @DisplayName("SLA 监控跨租户：全表扫描结果按 tenantId 分组计数，null 归 0 组，结束清理 ThreadLocal")
    public void testSlaMonitorGroupsByTenantAndClearsContext() {
        OmsComplaintOrder t1 = order(ComplaintStatus.ACCEPTED.getCode());
        t1.setTenantId(1L);
        t1.setEscalationLevel(2);
        OmsComplaintOrder t2 = order(ComplaintStatus.ACCEPTED.getCode());
        t2.setTenantId(2L);
        t2.setEscalationLevel(2);
        OmsComplaintOrder t3 = order(ComplaintStatus.ACCEPTED.getCode());
        t3.setTenantId(null);
        t3.setEscalationLevel(2);
        when(mapper.selectSlaOpenAllTenants()).thenReturn(java.util.List.of(t1, t2, t3));

        java.util.Map<String, Object> r = service.runSlaMonitor();

        assertEquals(3, r.get("scanned"));
        assertEquals(3, r.get("tenants"));
        assertEquals(0, r.get("escalated"));
        // 三条均已到 2 级，target<=current 幂等跳过，不产生更新与通知
        verify(mapper, never()).updateById(any(OmsComplaintOrder.class));
        // 每组处理完必须 clear，避免 XXL 线程池复用导致租户串号
        org.junit.jupiter.api.Assertions.assertNull(
                com.itxinfei.logistics.common.context.TenantContextHolder.getTenantId());
    }
}
