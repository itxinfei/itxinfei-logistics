package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.entity.SettlementOutbox;
import com.itxinfei.logistics.mapper.SettlementOutboxMapper;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import com.itxinfei.logistics.service.SettlementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 签收结算待发箱实现（B-1，2026-12-24）。
 *
 * <p>退避/上限口径对齐 {@link OutletStockOutboxServiceImpl}：BASE 30s、封顶 300s、最多 5 次；
 * 超出上限置「发送失败」待人工，不静默丢弃。</p>
 *
 * <p>{@code SettlementService} 用 {@code @Lazy} 注入：本服务被 OrderServiceImpl 依赖，
 * 而结算服务又反向依赖 IOrderService，显式打破循环。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SettlementOutboxServiceImpl implements ISettlementOutboxService {

    private static final int MAX_RETRY_COUNT = 5;
    private static final int BATCH_LIMIT = 50;
    /** 投递租约（分钟）：claim 时把 next_retry_time 原子后推，避免多实例重复扫描时重复投递 */
    private static final long LEASE_MINUTES = 2L;
    private static final long BASE_BACKOFF_SECONDS = 30L;
    private static final long MAX_BACKOFF_SECONDS = 300L;
    private static final int ERROR_MSG_MAX = 500;

    private final SettlementOutboxMapper outboxMapper;

    @Autowired
    @Lazy
    private SettlementService settlementService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void publish(Long orderId, String transportOrderId) {
        if (orderId == null) {
            log.warn("[结算待发箱] 忽略非法事件：orderId 为空");
            return;
        }
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) {
            log.warn("[结算待发箱] 当前线程无租户上下文，按 0 落库: orderId={}", orderId);
            tenantId = 0L;
        }
        LocalDateTime now = LocalDateTime.now();
        SettlementOutbox box = new SettlementOutbox();
        box.setTenantId(tenantId);
        box.setOrderId(orderId);
        box.setTransportOrderId(IdConverter.toLong(transportOrderId));
        box.setStatus(SettlementOutbox.STATUS_PENDING);
        box.setRetryCount(0);
        box.setCreateTime(now);
        box.setUpdateTime(now);
        try {
            outboxMapper.insert(box);
        } catch (DuplicateKeyException e) {
            // 双触发（MQ + 同步）并发登记同一订单：复用已存在行即可，它会被补偿任务扫到
            log.info("[结算待发箱] 订单[{}]已有待办（并发登记），跳过: {}", orderId, e.getMessage());
            return;
        }
        log.warn("[结算待发箱] 已登记结算补偿：orderId={}, transportOrderId={}, 租户={}",
                orderId, transportOrderId, tenantId);
    }

    @Override
    public Map<String, Object> retryPending() {
        List<SettlementOutbox> pending = outboxMapper.selectPending(
                SettlementOutbox.STATUS_PENDING, LocalDateTime.now(), BATCH_LIMIT);
        int sent = 0;
        int failed = 0;
        for (SettlementOutbox box : pending) {
            // 先原子抢租约：抢不到说明其它实例已在投递，跳过（多实例下防重复投递）
            if (!claim(box)) {
                continue;
            }
            boolean ok;
            boolean systemContext = false;
            try {
                if (box.getTenantId() != null) {
                    TenantContextHolder.setTenantId(box.getTenantId());
                    systemContext = true;
                }
                ok = settlementService.settle(String.valueOf(box.getOrderId()),
                        box.getTransportOrderId() == null ? null : String.valueOf(box.getTransportOrderId()));
            } catch (Exception e) {
                // settle 自身吞异常并回滚，这里兜住代理层意外（如事务拦截器异常）
                log.error("[结算待发箱] 结算调用异常: orderId={}", box.getOrderId(), e);
                ok = false;
            } finally {
                if (systemContext) {
                    TenantContextHolder.clear();
                }
            }
            if (ok) {
                outboxMapper.markSent(box.getId(), SettlementOutbox.STATUS_PENDING,
                        SettlementOutbox.STATUS_SENT, LocalDateTime.now());
                sent++;
            } else {
                markRetry(box, "结算仍未成功（详见 [结算] 日志）");
                failed++;
            }
        }
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("sent", sent);
        stat.put("failed", failed);
        stat.put("scanned", pending.size());
        if (sent > 0 || failed > 0) {
            log.warn("[结算待发箱] 本轮完成：{}", stat);
        }
        return stat;
    }

    /**
     * 抢占投递权：把到期的待发送行的 next_retry_time 原子后推为租约，抢不到说明别的实例在处理。
     * 租约到期后允许重新投递（settle 幂等，重复投递无副作用）。
     */
    private boolean claim(SettlementOutbox box) {
        LocalDateTime leaseUntil = LocalDateTime.now().plusMinutes(LEASE_MINUTES);
        return outboxMapper.update(null, new LambdaUpdateWrapper<SettlementOutbox>()
                .set(SettlementOutbox::getNextRetryTime, leaseUntil)
                .eq(SettlementOutbox::getId, box.getId())
                .eq(SettlementOutbox::getStatus, SettlementOutbox.STATUS_PENDING)
                .and(wrapper -> wrapper.isNull(SettlementOutbox::getNextRetryTime)
                        .or().le(SettlementOutbox::getNextRetryTime, LocalDateTime.now()))
        ) > 0;
    }

    /**
     * 记录一次投递失败：未超限按指数退避推迟，超限置「发送失败」待人工处理。
     */
    private void markRetry(SettlementOutbox box, String errorMsg) {
        int retried = (box.getRetryCount() == null ? 0 : box.getRetryCount()) + 1;
        LocalDateTime now = LocalDateTime.now();
        int status;
        LocalDateTime nextRetryTime;
        if (retried >= MAX_RETRY_COUNT) {
            status = SettlementOutbox.STATUS_FAILED;
            nextRetryTime = null;
            log.error("[结算待发箱] 订单[{}]重试 {} 次仍未成功，转人工处理", box.getOrderId(), retried);
        } else {
            status = SettlementOutbox.STATUS_PENDING;
            nextRetryTime = now.plusSeconds(backoffSeconds(retried));
        }
        outboxMapper.markRetry(box.getId(), status, nextRetryTime, truncate(errorMsg), now);
    }

    /**
     * 指数退避：30s 起翻倍，封顶 300s。
     */
    private long backoffSeconds(int retried) {
        long seconds = BASE_BACKOFF_SECONDS * (1L << Math.min(retried - 1, 5));
        return Math.min(seconds, MAX_BACKOFF_SECONDS);
    }

    private String truncate(String msg) {
        if (msg == null) {
            return null;
        }
        return msg.length() <= ERROR_MSG_MAX ? msg : msg.substring(0, ERROR_MSG_MAX);
    }
}
