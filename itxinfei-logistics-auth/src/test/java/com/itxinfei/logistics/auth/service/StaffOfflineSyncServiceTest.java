package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncDTO;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncVO;
import com.itxinfei.logistics.auth.entity.StaffOfflineSyncRecord;
import com.itxinfei.logistics.auth.mapper.StaffOfflineSyncRecordMapper;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OmsOrderInternalFeign;
import com.itxinfei.logistics.feign.WorkPickupDispatchInternalFeign;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * StaffOfflineSyncService 单测：批次校验、opType 分流、PICKUP_VERIFY 幂等与失败口径。
 * 不启 Spring 容器；RequestContext 为静态工具，用 MockedStatic 拦截。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("网点离线队列同步")
class StaffOfflineSyncServiceTest {

    @Mock
    private StaffOfflineSyncRecordMapper recordMapper;

    @Mock
    private OmsOrderInternalFeign omsOrderInternalFeign;

    @Mock
    private WorkPickupDispatchInternalFeign workPickupDispatchInternalFeign;

    /** 批量落库走的独立 BATCH session（2026-12-31 起新增记录经它一次写入） */
    @Mock
    private SqlSessionFactory sqlSessionFactory;

    @Mock
    private SqlSession sqlSession;

    @Mock
    private StaffOfflineSyncRecordMapper batchMapper;

    private StaffOfflineSyncService service;

    @BeforeEach
    void setUpBatchSession() {
        lenient().when(sqlSessionFactory.openSession(ExecutorType.BATCH, false)).thenReturn(sqlSession);
        lenient().when(sqlSession.getMapper(StaffOfflineSyncRecordMapper.class)).thenReturn(batchMapper);
        // 手工构造而非 @InjectMocks：服务有 4 个 final 字段，构造器注入在多参数下容易拿错实例，
        // 手工 new 能保证服务里用的正是下面这些 mock
        service = new StaffOfflineSyncService(recordMapper, omsOrderInternalFeign,
                workPickupDispatchInternalFeign, sqlSessionFactory);
    }

    private static StaffOfflineSyncDTO dtoOf(StaffOfflineSyncDTO.Item... items) {
        StaffOfflineSyncDTO dto = new StaffOfflineSyncDTO();
        dto.setItems(List.of(items));
        return dto;
    }

    private static StaffOfflineSyncDTO.Item item(String orderNo, String opType, Map<String, Object> payload) {        StaffOfflineSyncDTO.Item item = new StaffOfflineSyncDTO.Item();
        item.setOrderNo(orderNo);
        item.setOpType(opType);
        item.setPayload(payload);
        return item;
    }

    /**
     * 预查 stub：MyBatis-Plus 的 {@code selectList(Wrapper)} 是 default 方法，会委托给
     * {@code selectList(IPage, Wrapper)}；mock 时两个入口都要 stub，否则只拦一层会拿到空列表。
     * 两个都用 {@code lenient}，避免不同用例只用其中一个入口时被判「多余 stub」。
     */
    private void stubExisting(StaffOfflineSyncRecord... rows) {
        List<StaffOfflineSyncRecord> list = rows == null || rows.length == 0 ? List.of() : List.of(rows);
        // MP 的 selectList(Wrapper) 是 default 方法，在 mock 上会真实执行并委托给
        // selectList(IPage, Wrapper)；所以只桩双参入口即可，桩单参入口会被 default 实现绕过。
        // 带类型的 isNull 既消除与 selectList(Wrapper, ResultHandler) 的重载歧义，也满足匹配器配对
        lenient().when(recordMapper.selectList(
                        ArgumentMatchers.<IPage<StaffOfflineSyncRecord>>isNull(),
                        ArgumentMatchers.<Wrapper<StaffOfflineSyncRecord>>any()))
                .thenReturn(list);
        lenient().when(recordMapper.selectList(ArgumentMatchers.<Wrapper<StaffOfflineSyncRecord>>any()))
                .thenReturn(list);
    }

    @Test
    @DisplayName("空批次整批拒绝")
    void testEmptyBatchRejected() {
        StaffOfflineSyncDTO dto = new StaffOfflineSyncDTO();
        dto.setItems(new ArrayList<>());
        assertThrows(BizException.class, () -> service.sync(dto));
        assertThrows(BizException.class, () -> service.sync(null));
    }

    @Test
    @DisplayName("超过 100 条整批拒绝（前端须拆分重试）")
    void testOversizedBatchRejected() {
        List<StaffOfflineSyncDTO.Item> items = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            items.add(item("NO" + i, "DISPATCH_DRAG", null));
        }
        StaffOfflineSyncDTO dto = new StaffOfflineSyncDTO();
        dto.setItems(items);
        assertThrows(BizException.class, () -> service.sync(dto));
    }

    @Test
    @DisplayName("未实现的 opType 记 pending，不落库不调 OMS")
    void testPendingOpTypes() {
        StaffOfflineSyncDTO dto = dtoOf(
                item("NO1", "DISPATCH_DRAG", null),
                item("NO2", "PHOTO_UPLOAD", null),
                item("", "GPS_REPORT", null));

        StaffOfflineSyncVO vo = service.sync(dto);

        assertEquals(3, vo.getPending());
        assertEquals(0, vo.getSucceeded());
        verify(batchMapper, never()).insert(any(StaffOfflineSyncRecord.class));
        verify(omsOrderInternalFeign, never()).pickupVerify(anyString(), any());
    }

    @Test
    @DisplayName("opType 为空计入失败")
    void testBlankOpTypeFailed() {
        StaffOfflineSyncVO vo = service.sync(dtoOf(item("NO1", "  ", null)));
        assertEquals(1, vo.getFailed());
        assertTrue(vo.getFailures().get(0).getReason().contains("操作类型"));
    }

    @Test
    @DisplayName("核销缺单号/缺 orderId/缺取件码分别计入失败且不调 OMS")
    void testPickupVerifyValidation() {
        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item(null, "PICKUP_VERIFY", Map.of("orderId", "123")),
                item("NO2", "PICKUP_VERIFY", Map.of("pickupCode", "8888")),
                item("NO3", "PICKUP_VERIFY", Map.of("orderId", "123"))));

        assertEquals(3, vo.getFailed());
        assertEquals(0, vo.getSucceeded());
        verify(omsOrderInternalFeign, never()).pickupVerify(anyString(), any());
    }

    @Test
    @DisplayName("核销成功：调 OMS 并新增成功记录，核销人取登录态")
    void testPickupVerifySuccess() {
        stubExisting();
        when(omsOrderInternalFeign.pickupVerify(eq("123"), any()))
                .thenReturn(Result.ok().put("data", "ok"));

        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("999");
            StaffOfflineSyncVO vo = service.sync(dtoOf(
                    item("NO1", "PICKUP_VERIFY", Map.of("orderId", "123", "pickupCode", "8888"))));

            assertEquals(1, vo.getSucceeded());
            assertEquals(0, vo.getFailed());

            ArgumentCaptor<Map<String, String>> bodyCaptor = ArgumentCaptor.forClass(Map.class);
            verify(omsOrderInternalFeign).pickupVerify(eq("123"), bodyCaptor.capture());
            assertEquals("999", bodyCaptor.getValue().get("verifierId"));
            assertEquals("8888", bodyCaptor.getValue().get("pickupCode"));

            ArgumentCaptor<StaffOfflineSyncRecord> recordCaptor =
                    ArgumentCaptor.forClass(StaffOfflineSyncRecord.class);
            verify(batchMapper).insert(recordCaptor.capture());
            StaffOfflineSyncRecord record = recordCaptor.getValue();
            assertEquals("PICKUP_VERIFY", record.getOpType());
            assertEquals("NO1", record.getOrderNo());
            assertEquals("123", record.getBizId());
            assertEquals(1, record.getSyncStatus());
            assertEquals(999L, record.getOperatorId());
        }
    }

    @Test
    @DisplayName("已成功过的单号再次提交直接跳过（幂等），不再调 OMS")
    void testIdempotentSkip() {
        StaffOfflineSyncRecord exist = new StaffOfflineSyncRecord();
        exist.setId(1L);
        exist.setOpType("PICKUP_VERIFY");
        exist.setOrderNo("NO1");
        exist.setSyncStatus(1);
        exist.setRetryCount(0);
        stubExisting(exist);

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "PICKUP_VERIFY", Map.of("orderId", "123", "pickupCode", "8888"))));

        assertEquals(1, vo.getSkipped());
        assertEquals(0, vo.getSucceeded());
        verify(omsOrderInternalFeign, never()).pickupVerify(anyString(), any());
        verify(batchMapper, never()).insert(any(StaffOfflineSyncRecord.class));
    }

    @Test
    @DisplayName("OMS 调用异常计入失败并落失败记录，不抛出（不拖累整批）")
    void testOmsFailureRecorded() {
        stubExisting();
        when(omsOrderInternalFeign.pickupVerify(anyString(), any()))
                .thenThrow(new RuntimeException("read timed out"));

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "PICKUP_VERIFY", Map.of("orderId", "123", "pickupCode", "8888"))));

        assertEquals(1, vo.getFailed());
        assertTrue(vo.getFailures().get(0).getReason().contains("订单服务不可用"));
        ArgumentCaptor<StaffOfflineSyncRecord> captor = ArgumentCaptor.forClass(StaffOfflineSyncRecord.class);
        verify(batchMapper).insert(captor.capture());
        assertEquals(2, captor.getValue().getSyncStatus());
        assertEquals(1, captor.getValue().getRetryCount());
    }

    @Test
    @DisplayName("OMS 返回业务失败码计入失败并透出原因")
    void testOmsBusinessFailure() {
        stubExisting();
        when(omsOrderInternalFeign.pickupVerify(anyString(), any()))
                .thenReturn(Result.error(400, "取件码不正确"));

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "PICKUP_VERIFY", Map.of("orderId", "123", "pickupCode", "0000"))));

        assertEquals(1, vo.getFailed());
        assertEquals("取件码不正确", vo.getFailures().get(0).getReason());
    }

    @Test
    @DisplayName("网点入库成功：先 OMS 标记再 work 置任务完成，落 INBOUND_ARRIVE 成功记录")
    void testInboundArriveSuccess() {
        stubExisting();
        when(omsOrderInternalFeign.pickupArrive(eq("123"), any())).thenReturn(Result.ok());
        when(workPickupDispatchInternalFeign.findByOrderId(eq(123L), eq(2)))
                .thenReturn(Map.of("id", 456, "status", 1));
        when(workPickupDispatchInternalFeign.pickupArrived(eq(456L))).thenReturn(Result.ok());

        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("999");
            StaffOfflineSyncVO vo = service.sync(dtoOf(
                    item("NO1", "INBOUND_ARRIVE", Map.of("orderId", "123"))));

            assertEquals(1, vo.getSucceeded());
            assertEquals(0, vo.getFailed());

            ArgumentCaptor<Map<String, String>> bodyCaptor = ArgumentCaptor.forClass(Map.class);
            verify(omsOrderInternalFeign).pickupArrive(eq("123"), bodyCaptor.capture());
            assertEquals("999", bodyCaptor.getValue().get("operatorId"));
            // 顺序即口径：OMS 先、work 后（与在线编排一致）
            verify(workPickupDispatchInternalFeign).pickupArrived(456L);

            ArgumentCaptor<StaffOfflineSyncRecord> recordCaptor =
                    ArgumentCaptor.forClass(StaffOfflineSyncRecord.class);
            verify(batchMapper).insert(recordCaptor.capture());
            assertEquals("INBOUND_ARRIVE", recordCaptor.getValue().getOpType());
            assertEquals("123", recordCaptor.getValue().getBizId());
            assertEquals(1, recordCaptor.getValue().getSyncStatus());
        }
    }

    @Test
    @DisplayName("网点入库 OMS 失败：记失败且不调 work（不做半成功）")
    void testInboundArriveOmsFailureStopsBeforeWork() {
        stubExisting();
        when(omsOrderInternalFeign.pickupArrive(anyString(), any()))
                .thenReturn(Result.error(400, "订单不是到派送模式"));

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "INBOUND_ARRIVE", Map.of("orderId", "123"))));

        assertEquals(1, vo.getFailed());
        assertEquals("订单不是到派送模式", vo.getFailures().get(0).getReason());
        verify(workPickupDispatchInternalFeign, never()).findByOrderId(any(), any());
        verify(workPickupDispatchInternalFeign, never()).pickupArrived(any());
    }

    @Test
    @DisplayName("网点入库：订单在 work 侧没有派件任务时记失败")
    void testInboundArriveNoDispatchTask() {
        stubExisting();
        when(omsOrderInternalFeign.pickupArrive(anyString(), any())).thenReturn(Result.ok());
        when(workPickupDispatchInternalFeign.findByOrderId(any(), any())).thenReturn(null);

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "INBOUND_ARRIVE", Map.of("orderId", "123"))));

        assertEquals(1, vo.getFailed());
        assertEquals("派件任务不存在", vo.getFailures().get(0).getReason());
        verify(workPickupDispatchInternalFeign, never()).pickupArrived(any());
    }

    @Test
    @DisplayName("网点入库：任务已完成且签收状态非「已入自提点」时透出 work 的拒绝原因")
    void testInboundArriveTaskAlreadySignedOtherwise() {
        stubExisting();
        when(omsOrderInternalFeign.pickupArrive(anyString(), any())).thenReturn(Result.ok());
        when(workPickupDispatchInternalFeign.findByOrderId(any(), any()))
                .thenReturn(Map.of("id", 456, "status", 4, "signStatus", 1));
        when(workPickupDispatchInternalFeign.pickupArrived(eq(456L)))
                .thenReturn(Result.error(400, "任务已完成（签收状态非已入自提点），请勿重复入自提点"));

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "INBOUND_ARRIVE", Map.of("orderId", "123"))));

        assertEquals(1, vo.getFailed());
        assertTrue(vo.getFailures().get(0).getReason().contains("请勿重复入自提点"));
    }

    @Test
    @DisplayName("网点入库已成功过的单号再次提交直接跳过，两个下游都不调")
    void testInboundArriveIdempotentSkip() {
        StaffOfflineSyncRecord exist = new StaffOfflineSyncRecord();
        exist.setId(2L);
        exist.setOpType("INBOUND_ARRIVE");
        exist.setOrderNo("NO1");
        exist.setSyncStatus(1);
        exist.setRetryCount(0);
        stubExisting(exist);

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "INBOUND_ARRIVE", Map.of("orderId", "123"))));

        assertEquals(1, vo.getSkipped());
        verify(omsOrderInternalFeign, never()).pickupArrive(anyString(), any());
        verify(workPickupDispatchInternalFeign, never()).pickupArrived(any());
    }

    @Test
    @DisplayName("网点入库缺 orderId 直接失败，不调下游")
    void testInboundArriveMissingOrderId() {
        StaffOfflineSyncVO vo = service.sync(dtoOf(item("NO1", "INBOUND_ARRIVE", null)));

        assertEquals(1, vo.getFailed());
        assertTrue(vo.getFailures().get(0).getReason().contains("订单ID"));
        verify(omsOrderInternalFeign, never()).pickupArrive(anyString(), any());
    }

    @Test
    @DisplayName("一批多条只做一次批量预查（不再逐条 selectOne）")
    void testSinglePreloadQueryPerBatch() {
        stubExisting();
        when(omsOrderInternalFeign.pickupVerify(anyString(), any())).thenReturn(Result.ok());

        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("999");
            StaffOfflineSyncVO vo = service.sync(dtoOf(
                    item("NO1", "PICKUP_VERIFY", Map.of("orderId", "1", "pickupCode", "1")),
                    item("NO2", "PICKUP_VERIFY", Map.of("orderId", "2", "pickupCode", "2")),
                    item("NO3", "PICKUP_VERIFY", Map.of("orderId", "3", "pickupCode", "3")),
                    item("NO4", "GPS_REPORT", null)));

            assertEquals(3, vo.getSucceeded());
            assertEquals(1, vo.getPending());
            // 三条核销共用一次预查；GPS_REPORT 不参与预查；逐条 selectOne 已彻底移除
            verify(recordMapper, times(1)).selectList(any());
            verify(recordMapper, never()).selectOne(any());
        }
    }

    @Test
    @DisplayName("同批内相同单号：第一条落库后第二条按已存在记录处理，不重复插入")
    void testDuplicateOrderNoWithinBatch() {
        stubExisting();
        when(omsOrderInternalFeign.pickupVerify(anyString(), any())).thenReturn(Result.ok());

        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("999");
            StaffOfflineSyncVO vo = service.sync(dtoOf(
                    item("DUP-1", "PICKUP_VERIFY", Map.of("orderId", "1", "pickupCode", "1")),
                    item("DUP-1", "PICKUP_VERIFY", Map.of("orderId", "1", "pickupCode", "1"))));

            // 第一条成功插入并回填索引，第二条按「已成功」跳过
            assertEquals(1, vo.getSucceeded());
            assertEquals(1, vo.getSkipped());
            verify(batchMapper, times(1)).insert(any(StaffOfflineSyncRecord.class));
        }
    }

    @Test
    @DisplayName("混合批次：成功/跳过/待实现各计各的，互不影响")
    void testMixedBatch() {
        StaffOfflineSyncRecord exist = new StaffOfflineSyncRecord();
        exist.setId(1L);
        exist.setOpType("PICKUP_VERIFY");
        exist.setOrderNo("NO-SKIP");
        exist.setSyncStatus(1);
        exist.setRetryCount(0);
        stubExisting(exist);
        when(omsOrderInternalFeign.pickupVerify(anyString(), any())).thenReturn(Result.ok());

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO-OK", "PICKUP_VERIFY", Map.of("orderId", "1", "pickupCode", "1")),
                item("NO-PENDING", "GPS_REPORT", null),
                item("NO-SKIP", "PICKUP_VERIFY", Map.of("orderId", "2", "pickupCode", "2"))));

        assertEquals(3, vo.getTotal());
        assertEquals(1, vo.getSucceeded());
        assertEquals(1, vo.getSkipped());
        assertEquals(1, vo.getPending());
        verify(omsOrderInternalFeign, times(1)).pickupVerify(anyString(), any());
    }
}
