package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.EventOutboxEntity;
import com.itxinfei.logistics.mapper.EventOutboxMapper;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.mq.EventPublisher;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 领域事件待发箱服务单测（D13）
 *
 * <p>覆盖：参数校验、首次发送成功/失败退避、重试超限转失败、幂等、补偿扫描、人工重发。
 * 纯 Mockito，不启 Spring 上下文；lambda 条件需先初始化 MP 表信息缓存。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@ExtendWith(MockitoExtension.class)
class EventOutboxServiceImplTest {

    private static final String EVENT_TYPE = "ORDER_CONFIRMED";

    @Mock
    private EventOutboxMapper eventOutboxMapper;

    @Mock
    private EventPublisher eventPublisher;

    private EventOutboxServiceImpl service;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, EventOutboxEntity.class);
        service = new EventOutboxServiceImpl();
        ReflectionTestUtils.setField(service, "eventOutboxMapper", eventOutboxMapper);
        ReflectionTestUtils.setField(service, "eventPublisher", eventPublisher);
    }

    @Test
    void publish_参数缺失_抛异常且不落库() {
        EventPublishCmd cmd = new EventPublishCmd();
        cmd.setEventId("e-1");
        cmd.setEventType(EVENT_TYPE);
        // payload 为空

        assertThrows(IllegalArgumentException.class, () -> service.publish(cmd));
        assertThrows(IllegalArgumentException.class, () -> service.publish(null));
        verify(eventOutboxMapper, never()).insert(ArgumentMatchers.<EventOutboxEntity>any());
    }

    @Test
    void publish_新事件_首次发送成功_置已发送() {
        when(eventOutboxMapper.selectOne(any())).thenReturn(null);
        when(eventPublisher.sendRaw(eq(EVENT_TYPE), any())).thenReturn(true);
        when(eventOutboxMapper.update(ArgumentMatchers.<EventOutboxEntity>any(), any())).thenReturn(1);

        assertTrue(service.publish(cmd("e-new")));

        // insert 断言不变字段；状态回写改为 CAS 条件更新（R-dispatch-002），故断言 update(entity, wrapper)。
        verify(eventOutboxMapper).insert(ArgumentMatchers.<EventOutboxEntity>argThat(e ->
                EVENT_TYPE.equals(e.getEventType())
                        && "e-new".equals(e.getEventId())
                        && e.getTenantId() == 1L));
        verify(eventOutboxMapper).update(ArgumentMatchers.<EventOutboxEntity>argThat(e ->
                e.getStatus() == EventOutboxEntity.STATUS_SENT
                        && e.getSentTime() != null
                        && e.getErrorMsg() == null), any());
    }

    @Test
    void publish_已发送事件_幂等返回成功且不重复投递() {
        EventOutboxEntity sent = entity("e-sent", EventOutboxEntity.STATUS_SENT, 5, null);
        when(eventOutboxMapper.selectOne(any())).thenReturn(sent);

        assertTrue(service.publish(cmd("e-sent")));

        verify(eventOutboxMapper, never()).insert(ArgumentMatchers.<EventOutboxEntity>any());
        verify(eventPublisher, never()).sendRaw(any(), any());
        verify(eventOutboxMapper, never()).update(ArgumentMatchers.<EventOutboxEntity>any(), any());
        verify(eventOutboxMapper, never()).updateById(ArgumentMatchers.<EventOutboxEntity>any());
    }

    @Test
    void publish_发送失败_累加计数并进入退避待发() {
        when(eventOutboxMapper.selectOne(any())).thenReturn(null);
        when(eventPublisher.sendRaw(any(), any())).thenReturn(false);
        when(eventOutboxMapper.update(ArgumentMatchers.<EventOutboxEntity>any(), any())).thenReturn(1);

        assertFalse(service.publish(cmd("e-fail")));

        verify(eventOutboxMapper).update(ArgumentMatchers.<EventOutboxEntity>argThat(e ->
                e.getStatus() == EventOutboxEntity.STATUS_PENDING
                        && e.getRetryCount() == 1
                        && e.getNextRetryTime() != null), any());
    }

    @Test
    void publish_重试超限_置发送失败待人工() {
        // 库里已累计 4 次：本次发送再失败即第 5 次，必须转「发送失败」待人工。
        // 注意 R-dispatch-002 后 trySend 不再原地改 entity，重试数从库里读出的值递增。
        EventOutboxEntity entity = entity("e-max", EventOutboxEntity.STATUS_PENDING, 4, LocalDateTime.now());
        when(eventOutboxMapper.selectOne(any())).thenReturn(entity);
        when(eventPublisher.sendRaw(any(), any())).thenReturn(false);
        when(eventOutboxMapper.update(ArgumentMatchers.<EventOutboxEntity>any(), any())).thenReturn(1);

        assertFalse(service.publish(cmd("e-max")));

        ArgumentCaptor<EventOutboxEntity> captor = ArgumentCaptor.forClass(EventOutboxEntity.class);
        verify(eventOutboxMapper).update(captor.capture(), any());
        EventOutboxEntity written = captor.getValue();
        assertEquals(EventOutboxEntity.STATUS_FAILED, written.getStatus());
        assertEquals(5, written.getRetryCount());
        assertNotNull(written.getErrorMsg());
        assertNull(written.getNextRetryTime());
    }

    @Test
    void retryPending_补发到期待发件并回写已发送() {
        EventOutboxEntity due = entity("e-due", EventOutboxEntity.STATUS_PENDING, 1,
                LocalDateTime.now().minusMinutes(1));
        when(eventOutboxMapper.selectList(any())).thenReturn(Collections.singletonList(due));
        when(eventPublisher.sendRaw(any(), any())).thenReturn(true);
        when(eventOutboxMapper.update(ArgumentMatchers.<EventOutboxEntity>any(), any())).thenReturn(1);

        int ok = service.retryPending();

        assertEquals(1, ok);
        verify(eventOutboxMapper).update(ArgumentMatchers.<EventOutboxEntity>argThat(
                e -> e.getStatus() == EventOutboxEntity.STATUS_SENT), any());
    }

    @Test
    void retryPending_无到期件_直接返回零() {
        when(eventOutboxMapper.selectList(any())).thenReturn(Collections.emptyList());

        assertEquals(0, service.retryPending());
        verify(eventPublisher, never()).sendRaw(any(), any());
    }

    @Test
    void resend_失败件重置为待发并立即发送成功() {
        EventOutboxEntity failed = entity("e-retry", EventOutboxEntity.STATUS_FAILED, 5, null);
        when(eventOutboxMapper.selectById(9L)).thenReturn(failed);
        when(eventPublisher.sendRaw(any(), any())).thenReturn(true);
        when(eventOutboxMapper.update(ArgumentMatchers.<EventOutboxEntity>any(), any())).thenReturn(1);

        assertTrue(service.resend(9L));

        // 重置走 updateById（复位状态/重试数），发送结果回写走 CAS 条件更新（R-dispatch-002）
        verify(eventOutboxMapper).updateById(ArgumentMatchers.<EventOutboxEntity>argThat(e ->
                e.getStatus() == EventOutboxEntity.STATUS_PENDING && e.getRetryCount() == 0));
        verify(eventOutboxMapper).update(ArgumentMatchers.<EventOutboxEntity>argThat(e ->
                e.getStatus() == EventOutboxEntity.STATUS_SENT
                        && e.getSentTime() != null), any());
    }

    @Test
    void resend_不存在_抛异常() {
        when(eventOutboxMapper.selectById(anyLong())).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> service.resend(404L));
        verify(eventPublisher, never()).sendRaw(any(), any());
    }

    @Test
    void listFailed_原样透传查询结果() {
        List<EventOutboxEntity> failed = Collections.singletonList(
                entity("e-f1", EventOutboxEntity.STATUS_FAILED, 5, null));
        when(eventOutboxMapper.selectList(any())).thenReturn(failed);

        assertSame(failed, service.listFailed());
    }

    private EventPublishCmd cmd(String eventId) {
        EventPublishCmd cmd = new EventPublishCmd();
        cmd.setEventId(eventId);
        cmd.setEventType(EVENT_TYPE);
        cmd.setPayload("{\"eventId\":\"" + eventId + "\"}");
        cmd.setTenantId(1L);
        return cmd;
    }

    private EventOutboxEntity entity(String eventId, int status, int retryCount, LocalDateTime nextRetryTime) {
        EventOutboxEntity entity = new EventOutboxEntity();
        entity.setId(1L);
        entity.setTenantId(1L);
        entity.setEventId(eventId);
        entity.setEventType(EVENT_TYPE);
        entity.setPayload("{}");
        entity.setStatus(status);
        entity.setRetryCount(retryCount);
        entity.setNextRetryTime(nextRetryTime);
        entity.setCreateTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        return entity;
    }


}