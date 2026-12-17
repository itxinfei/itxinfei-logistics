package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.SignConfirmRequestDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.SignCompensation;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.mapper.SignCompensationMapper;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import com.itxinfei.logistics.service.ITransportOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C2 签收跨服务补偿单元测试
 *
 * <p>覆盖：第一段(运单)失败、第二段(订单)失败、第三段(派件任务)失败、重试成功、
 * 重复消息幂等、开关关闭回退。</p>
 */
public class SignConfirmServiceImplTest {

    private SignConfirmServiceImpl signConfirmService;
    private SignCompensationMapper signCompensationMapper;
    private ITransportOrderService transportOrderService;
    private ITaskPickupDispatchService taskPickupDispatchService;
    private OrderFeign orderFeign;

    @BeforeEach
    public void setUp() {
        signConfirmService = new SignConfirmServiceImpl();
        signCompensationMapper = mock(SignCompensationMapper.class);
        transportOrderService = mock(ITransportOrderService.class);
        taskPickupDispatchService = mock(ITaskPickupDispatchService.class);
        orderFeign = mock(OrderFeign.class);

        ReflectionTestUtils.setField(signConfirmService, "enabled", true);
        ReflectionTestUtils.setField(signConfirmService, "maxRetry", 10);
        ReflectionTestUtils.setField(signConfirmService, "retryDelaySeconds", 120);
        ReflectionTestUtils.setField(signConfirmService, "batchSize", 50);
        ReflectionTestUtils.setField(signConfirmService, "signCompensationMapper", signCompensationMapper);
        ReflectionTestUtils.setField(signConfirmService, "transportOrderService", transportOrderService);
        ReflectionTestUtils.setField(signConfirmService, "taskPickupDispatchService", taskPickupDispatchService);
        ReflectionTestUtils.setField(signConfirmService, "orderFeign", orderFeign);
    }

    private SignConfirmRequestDTO request() {
        SignConfirmRequestDTO request = new SignConfirmRequestDTO();
        request.setSignNo("SIGN-88001");
        request.setOrderId("66001");
        request.setTransportOrderId(88001L);
        request.setTaskId(77001L);
        request.setSigned(true);
        request.setSettlementMode("POSTPAID");
        request.setOperatorId("1001");
        request.setSignSignature("sig");
        return request;
    }

    private OrderDTO omsUpdated() {
        OrderDTO dto = new OrderDTO();
        dto.setId("66001");
        return dto;
    }

    /** 第一段（运单）失败：本地整体回滚，不中继订单 */
    @Test
    public void transportOrderFailureShouldAbortBeforeRelay() {
        when(signCompensationMapper.selectOne(any())).thenReturn(null);
        when(signCompensationMapper.insert(any(SignCompensation.class))).thenReturn(1);
        when(transportOrderService.updateById(any(TransportOrder.class))).thenReturn(false);

        assertThrows(XfException.class, () -> signConfirmService.confirm(request()));

        verify(taskPickupDispatchService, never()).updateById(any(TaskPickupDispatch.class));
        verify(orderFeign, never()).updateById(anyString(), any(OrderDTO.class));
    }

    /** 第三段（派件任务）失败：同样整体回滚，不中继订单 */
    @Test
    public void pickupTaskFailureShouldAbortBeforeRelay() {
        when(signCompensationMapper.selectOne(any())).thenReturn(null);
        when(signCompensationMapper.insert(any(SignCompensation.class))).thenReturn(1);
        when(transportOrderService.updateById(any(TransportOrder.class))).thenReturn(true);
        when(taskPickupDispatchService.updateById(any(TaskPickupDispatch.class))).thenReturn(false);

        assertThrows(XfException.class, () -> signConfirmService.confirm(request()));

        verify(orderFeign, never()).updateById(anyString(), any(OrderDTO.class));
    }

    /** 第二段（订单）失败：本地已提交，消息置待重试，返回业务错误 */
    @Test
    public void omsRelayFailureShouldKeepMessagePending() {
        when(signCompensationMapper.selectOne(any())).thenReturn(null);
        when(signCompensationMapper.insert(any(SignCompensation.class))).thenReturn(1);
        when(transportOrderService.updateById(any(TransportOrder.class))).thenReturn(true);
        when(taskPickupDispatchService.updateById(any(TaskPickupDispatch.class))).thenReturn(true);
        // Feign 把 oms 业务错误体反序列化成空 DTO
        when(orderFeign.updateById(anyString(), any(OrderDTO.class))).thenReturn(null);

        Result result = signConfirmService.confirm(request());

        assertEquals(500, result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("补偿"));
        verify(signCompensationMapper).updateById(any(SignCompensation.class));
    }

    /** 重试成功：待中继消息补齐订单后置已完成 */
    @Test
    public void retryShouldCompletePendingMessage() {
        SignCompensation pending = new SignCompensation();
        pending.setId(1L);
        pending.setSignNo("SIGN-88001");
        pending.setOrderId("66001");
        pending.setTransportOrderId(88001L);
        pending.setTaskId(77001L);
        pending.setSigned(true);
        pending.setStatus(SignCompensation.STATUS_PENDING);
        pending.setRetryCount(1);
        pending.setNextRetryTime(LocalDateTime.now().minusMinutes(1));
        List<SignCompensation> pendingList = Collections.singletonList(pending);
        when(signCompensationMapper.selectList(any())).thenReturn(pendingList);
        when(transportOrderService.updateById(any(TransportOrder.class))).thenReturn(true);
        when(taskPickupDispatchService.updateById(any(TaskPickupDispatch.class))).thenReturn(true);
        when(orderFeign.updateById(anyString(), any(OrderDTO.class))).thenReturn(omsUpdated());

        int done = signConfirmService.retryPending();

        assertEquals(1, done);
        assertEquals(SignCompensation.STATUS_DONE, pending.getStatus());
        assertEquals(0, pending.getRetryCount());
        verify(signCompensationMapper).updateById(pending);
    }

    /** 重试仍失败：重试次数+1，保持待重试（不误置已完成） */
    @Test
    public void retryFailureShouldIncrementRetryCount() {
        SignCompensation pending = new SignCompensation();
        pending.setId(2L);
        pending.setSignNo("SIGN-88002");
        pending.setOrderId("66002");
        pending.setTransportOrderId(88002L);
        pending.setTaskId(77002L);
        pending.setSigned(false);
        pending.setStatus(SignCompensation.STATUS_PENDING);
        pending.setRetryCount(3);
        pending.setNextRetryTime(LocalDateTime.now().minusMinutes(1));
        when(signCompensationMapper.selectList(any())).thenReturn(Collections.singletonList(pending));
        when(transportOrderService.updateById(any(TransportOrder.class))).thenReturn(true);
        when(taskPickupDispatchService.updateById(any(TaskPickupDispatch.class))).thenReturn(true);
        when(orderFeign.updateById(anyString(), any(OrderDTO.class))).thenReturn(null);

        int done = signConfirmService.retryPending();

        assertEquals(0, done);
        assertEquals(4, pending.getRetryCount());
        assertEquals(SignCompensation.STATUS_PENDING, pending.getStatus());
    }

    /** 重复消息幂等：已完成的同 signNo 直接返回成功，不再重复写 */
    @Test
    public void duplicateSignNoShouldBeIdempotent() {
        SignCompensation doneMessage = new SignCompensation();
        doneMessage.setId(3L);
        doneMessage.setSignNo("SIGN-88001");
        doneMessage.setStatus(SignCompensation.STATUS_DONE);
        when(signCompensationMapper.selectOne(any())).thenReturn(doneMessage);

        Result result = signConfirmService.confirm(request());

        assertEquals(0, result.get("code"));
        verify(signCompensationMapper, never()).insert(any(SignCompensation.class));
        verify(transportOrderService, never()).updateById(any(TransportOrder.class));
        verify(taskPickupDispatchService, never()).updateById(any(TaskPickupDispatch.class));
        verify(orderFeign, never()).updateById(anyString(), any(OrderDTO.class));
    }

    /** 开关关闭回退：零副作用，不建消息、不调用任何下游 */
    @Test
    public void disabledShouldHaveNoSideEffect() {
        ReflectionTestUtils.setField(signConfirmService, "enabled", false);

        Result result = signConfirmService.confirm(request());
        int retried = signConfirmService.retryPending();

        assertEquals(400, result.get("code"));
        assertEquals(0, retried);
        verify(signCompensationMapper, never()).selectOne(any());
        verify(signCompensationMapper, never()).insert(any(SignCompensation.class));
        verify(transportOrderService, never()).updateById(any(TransportOrder.class));
        verify(orderFeign, never()).updateById(anyString(), any(OrderDTO.class));
    }
}
