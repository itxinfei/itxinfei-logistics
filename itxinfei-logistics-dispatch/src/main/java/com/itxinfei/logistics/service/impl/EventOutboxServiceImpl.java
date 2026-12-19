package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.EventOutboxEntity;
import com.itxinfei.logistics.mapper.EventOutboxMapper;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.mq.EventPublisher;
import com.itxinfei.logistics.service.IEventOutboxService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 领域事件待发箱服务实现（D13）
 *
 * <p>发送复用 {@link EventPublisher#sendRaw(String, String)}（单次、返回成败），
 * 重试/补发语义只此一处，避免进程内重试与表补偿双口径。</p>
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@Slf4j
@Service
public class EventOutboxServiceImpl implements IEventOutboxService {

    /**
     * 补偿重发次数上限，超限置「发送失败」待人工
     */
    private static final int MAX_RETRY_COUNT = 5;

    /**
     * 首次退避基数（秒），按 2^(n-1) 递增
     */
    private static final long BASE_BACKOFF_SECONDS = 30L;

    /**
     * 退避封顶（秒）
     */
    private static final long MAX_BACKOFF_SECONDS = 300L;

    /**
     * 单次补偿扫描条数上限（防止积压时单轮过长）
     */
    private static final int SCAN_LIMIT = 50;

    /**
     * 失败件查询条数上限
     */
    private static final int FAILED_QUERY_LIMIT = 100;

    @Autowired
    private EventOutboxMapper eventOutboxMapper;

    @Autowired
    private EventPublisher eventPublisher;

    @Override
    public boolean publish(EventPublishCmd cmd) {
        if (cmd == null || StringUtils.isBlank(cmd.getEventId())
                || StringUtils.isBlank(cmd.getEventType()) || StringUtils.isBlank(cmd.getPayload())) {
            throw new IllegalArgumentException("事件发布参数不完整：eventId/eventType/payload 均不能为空");
        }
        Long tenantId = cmd.getTenantId() != null ? cmd.getTenantId() : TenantContextHolder.getTenantId();
        if (tenantId == null) {
            log.warn("[事件待发箱] 事件未携带租户且当前线程无租户上下文，按 0 落库: eventType={}, eventId={}",
                    cmd.getEventType(), cmd.getEventId());
            tenantId = 0L;
        }

        EventOutboxEntity entity = selectByEventId(cmd.getEventId());
        if (entity == null) {
            LocalDateTime now = LocalDateTime.now();
            entity = new EventOutboxEntity();
            entity.setTenantId(tenantId);
            entity.setEventId(cmd.getEventId());
            entity.setEventType(cmd.getEventType());
            entity.setPayload(cmd.getPayload());
            entity.setStatus(EventOutboxEntity.STATUS_PENDING);
            entity.setRetryCount(0);
            entity.setNextRetryTime(now);
            entity.setCreateTime(now);
            entity.setUpdateTime(now);
            try {
                eventOutboxMapper.insert(entity);
            } catch (DuplicateKeyException dup) {
                // 并发下同一 eventId 抢插：改为复用已存在行，继续走发送
                entity = selectByEventId(cmd.getEventId());
                if (entity == null) {
                    throw dup;
                }
                log.info("[事件待发箱] 事件已存在（并发插入），复用原记录: eventId={}", cmd.getEventId());
            }
        }
        if (entity.getStatus() != null && entity.getStatus() == EventOutboxEntity.STATUS_SENT) {
            // 幂等：上游重推同一 eventId 不重复投递
            return true;
        }
        return trySend(entity);
    }

    @Override
    public int retryPending() {
        LocalDateTime now = LocalDateTime.now();
        List<EventOutboxEntity> pending = eventOutboxMapper.selectList(
                new LambdaQueryWrapper<EventOutboxEntity>()
                        .eq(EventOutboxEntity::getStatus, EventOutboxEntity.STATUS_PENDING)
                        .and(wrapper -> wrapper.isNull(EventOutboxEntity::getNextRetryTime)
                                .or().le(EventOutboxEntity::getNextRetryTime, now))
                        .orderByAsc(EventOutboxEntity::getNextRetryTime)
                        .last("limit " + SCAN_LIMIT));
        if (pending.isEmpty()) {
            return 0;
        }
        int ok = 0;
        for (EventOutboxEntity entity : pending) {
            if (trySend(entity)) {
                ok++;
            }
        }
        log.info("[事件待发箱] 补偿扫描 {} 条，本次送达 {} 条", pending.size(), ok);
        return ok;
    }

    @Override
    public boolean resend(Long id) {
        EventOutboxEntity entity = eventOutboxMapper.selectById(id);
        if (entity == null) {
            throw new IllegalArgumentException("事件不存在: " + id);
        }
        LocalDateTime now = LocalDateTime.now();
        entity.setStatus(EventOutboxEntity.STATUS_PENDING);
        entity.setRetryCount(0);
        entity.setNextRetryTime(now);
        entity.setErrorMsg(null);
        entity.setSentTime(null);
        entity.setUpdateTime(now);
        eventOutboxMapper.updateById(entity);
        return trySend(entity);
    }

    @Override
    public List<EventOutboxEntity> listFailed() {
        return eventOutboxMapper.selectList(new LambdaQueryWrapper<EventOutboxEntity>()
                .eq(EventOutboxEntity::getStatus, EventOutboxEntity.STATUS_FAILED)
                .orderByDesc(EventOutboxEntity::getUpdateTime)
                .last("limit " + FAILED_QUERY_LIMIT));
    }

    /**
     * 尝试发送并回写状态：成功置「已发送」；失败累加重试计数，未超限进入退避待发，超限置「发送失败」。
     */
    private boolean trySend(EventOutboxEntity entity) {
        boolean sent;
        try {
            sent = eventPublisher.sendRaw(entity.getEventType(), entity.getPayload());
        } catch (Exception e) {
            sent = false;
            log.error("[事件待发箱] 发送调用异常: eventId={}", entity.getEventId(), e);
        }

        LocalDateTime now = LocalDateTime.now();
        if (sent) {
            entity.setStatus(EventOutboxEntity.STATUS_SENT);
            entity.setSentTime(now);
            entity.setErrorMsg(null);
        } else {
            int retry = (entity.getRetryCount() == null ? 0 : entity.getRetryCount()) + 1;
            entity.setRetryCount(retry);
            if (retry >= MAX_RETRY_COUNT) {
                entity.setStatus(EventOutboxEntity.STATUS_FAILED);
                entity.setNextRetryTime(null);
                entity.setErrorMsg(truncate("发送失败，累计重试 " + retry + " 次，待人工处理"));
                log.error("[事件待发箱] 事件发送失败（重试超限）: eventId={}, eventType={}",
                        entity.getEventId(), entity.getEventType());
            } else {
                entity.setStatus(EventOutboxEntity.STATUS_PENDING);
                entity.setNextRetryTime(now.plusSeconds(backoffSeconds(retry)));
                entity.setErrorMsg(truncate("发送失败，第 " + retry + " 次重试未完成"));
            }
        }
        entity.setUpdateTime(now);
        eventOutboxMapper.updateById(entity);
        return sent;
    }

    private EventOutboxEntity selectByEventId(String eventId) {
        return eventOutboxMapper.selectOne(new LambdaQueryWrapper<EventOutboxEntity>()
                .eq(EventOutboxEntity::getEventId, eventId)
                .last("limit 1"));
    }

    private long backoffSeconds(int retry) {
        long seconds = BASE_BACKOFF_SECONDS * (1L << Math.min(Math.max(retry - 1, 0), 5));
        return Math.min(seconds, MAX_BACKOFF_SECONDS);
    }

    private String truncate(String msg) {
        if (msg == null) {
            return null;
        }
        return msg.length() > 480 ? msg.substring(0, 480) : msg;
    }
}