package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncDTO;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncVO;
import com.itxinfei.logistics.auth.entity.StaffOfflineSyncRecord;
import com.itxinfei.logistics.auth.mapper.StaffOfflineSyncRecordMapper;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OmsOrderInternalFeign;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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

    /** 批量落库走的独立 BATCH session（2026-12-31 起新增记录经它一次写入） */
    @Mock
    private SqlSessionFactory sqlSessionFactory;

    @Mock
    private SqlSession sqlSession;

    @Mock
    private StaffOfflineSyncRecordMapper batchMapper;

    @InjectMocks
    private StaffOfflineSyncService service;

    @BeforeEach
    void setUpBatchSession() {
        lenient().when(sqlSessionFactory.openSession(ExecutorType.BATCH, false)).thenReturn(sqlSession);
        lenient().when(sqlSession.getMapper(StaffOfflineSyncRecordMapper.class)).thenReturn(batchMapper);
    }

    private static StaffOfflineSyncDTO dtoOf(StaffOfflineSyncDTO.Item... items) {
        StaffOfflineSyncDTO dto = new StaffOfflineSyncDTO();
        dto.setItems(List.of(items));
        return dto;
    }

    private static StaffOfflineSyncDTO.Item item(String orderNo, String opType, Map<String, Object> payload) {
        StaffOfflineSyncDTO.Item item = new StaffOfflineSyncDTO.Item();
        item.setOrderNo(orderNo);
        item.setOpType(opType);
        item.setPayload(payload);
        return item;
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
        when(recordMapper.selectList(any())).thenReturn(List.of());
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
        when(recordMapper.selectList(any())).thenReturn(List.of(exist));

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
        when(recordMapper.selectList(any())).thenReturn(List.of());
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
        when(recordMapper.selectList(any())).thenReturn(List.of());
        when(omsOrderInternalFeign.pickupVerify(anyString(), any()))
                .thenReturn(Result.error(400, "取件码不正确"));

        StaffOfflineSyncVO vo = service.sync(dtoOf(
                item("NO1", "PICKUP_VERIFY", Map.of("orderId", "123", "pickupCode", "0000"))));

        assertEquals(1, vo.getFailed());
        assertEquals("取件码不正确", vo.getFailures().get(0).getReason());
    }

    @Test
    @DisplayName("一批多条只做一次批量预查（不再逐条 selectOne）")
    void testSinglePreloadQueryPerBatch() {
        when(recordMapper.selectList(any())).thenReturn(List.of());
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
        when(recordMapper.selectList(any())).thenReturn(List.of());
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
        when(recordMapper.selectList(any())).thenReturn(List.of(exist));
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
