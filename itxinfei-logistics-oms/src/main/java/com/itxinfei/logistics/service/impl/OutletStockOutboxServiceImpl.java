package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.DTO.OutletStockChangeItemDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OutletStockOutbox;
import com.itxinfei.logistics.feign.OutletFeign;
import com.itxinfei.logistics.mapper.OutletStockOutboxMapper;
import com.itxinfei.logistics.service.IOutletStockOutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 网点库存待发箱实现。
 *
 * <p>退避与上限对齐 dispatch 的 {@code EventOutboxServiceImpl}（BASE 30s、封顶 300s、最多 5 次），
 * 保持两处待发箱的运维口径一致。超出上限置「发送失败」待人工处理，不静默丢弃。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutletStockOutboxServiceImpl implements IOutletStockOutboxService {

    private static final int MAX_RETRY_COUNT = 5;
    /**
     * 单批扫描上限。2026-12-31 由 50 提到 200：投递已改成整批一次 Feign + auth 侧按网点聚合，
     * 单批条数不再受「逐条 HTTP 往返」限制，吞吐上限从「批次 × 调度频率」放开。
     * 上限仍受 auth 侧 500 条校验保护（见 OutletService.changeStockBatch）。
     */
    private static final int BATCH_LIMIT = 200;
    /** 投递租约（分钟）：claim 时把 next_retry_time 原子后推，避免多实例重复扫描时重复投递 */
    private static final long LEASE_MINUTES = 2L;
    private static final long BASE_BACKOFF_SECONDS = 30L;
    private static final long MAX_BACKOFF_SECONDS = 300L;
    private static final int ERROR_MSG_MAX = 500;

    private final OutletStockOutboxMapper outboxMapper;
    private final OutletFeign outletFeign;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void publish(Long orgId, Integer delta) {
        if (orgId == null || delta == null || delta == 0) {
            log.warn("[库存待发箱] 忽略非法事件：orgId={}, delta={}", orgId, delta);
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        OutletStockOutbox box = new OutletStockOutbox();
        box.setTenantId(TenantContextHolder.getTenantId());
        box.setEventId(UUID.randomUUID().toString().replace("-", ""));
        box.setOrgId(orgId);
        box.setDelta(delta);
        box.setStatus(OutletStockOutbox.STATUS_PENDING);
        box.setRetryCount(0);
        box.setCreateTime(now);
        box.setUpdateTime(now);
        outboxMapper.insert(box);
        log.info("[库存待发箱] 已登记事件 {}：网点 {} 变化 {}", box.getEventId(), orgId, delta);
    }

    @Override
    public Map<String, Object> retryPending() {
        List<OutletStockOutbox> pending = outboxMapper.selectPending(
                OutletStockOutbox.STATUS_PENDING, LocalDateTime.now(), BATCH_LIMIT);
        int sent = 0;
        int failed = 0;
        // 先原子抢租约，抢到的一起打包成一批投递（同一批发一次 Feign，不再逐条往返）
        List<OutletStockOutbox> claimed = new ArrayList<>();
        for (OutletStockOutbox box : pending) {
            if (claim(box)) {
                claimed.add(box);
            }
        }
        if (!claimed.isEmpty()) {
            List<OutletStockChangeItemDTO> items = new ArrayList<>(claimed.size());
            for (OutletStockOutbox box : claimed) {
                OutletStockChangeItemDTO item = new OutletStockChangeItemDTO();
                item.setEventId(box.getEventId());
                item.setOrgId(box.getOrgId());
                item.setDelta(box.getDelta());
                items.add(item);
            }
            try {
                Result result = outletFeign.changeStockBatch(items);
                boolean ok = result != null && Integer.valueOf(0).equals(result.get("code"));
                if (ok) {
                    for (OutletStockOutbox box : claimed) {
                        outboxMapper.markSent(box.getId(), OutletStockOutbox.STATUS_PENDING,
                                OutletStockOutbox.STATUS_SENT, LocalDateTime.now());
                        sent++;
                    }
                } else {
                    String msg = result == null ? "无返回" : String.valueOf(result.get("msg"));
                    for (OutletStockOutbox box : claimed) {
                        markRetry(box, msg);
                        failed++;
                    }
                }
            } catch (Exception e) {
                log.warn("[库存待发箱] 批量投递异常（本批 {} 条）：{}", claimed.size(), e.getMessage());
                for (OutletStockOutbox box : claimed) {
                    markRetry(box, e.getMessage());
                    failed++;
                }
            }
        }
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("sent", sent);
        stat.put("failed", failed);
        stat.put("scanned", pending.size());
        return stat;
    }

    /**
     * 抢占投递权：把到期的待发送行的 next_retry_time 原子后推为租约，抢不到说明别的实例在处理。
     * 租约到期后允许重新投递（at-least-once，远端按 eventId 幂等兜底）。
     */
    private boolean claim(OutletStockOutbox box) {
        LocalDateTime leaseUntil = LocalDateTime.now().plusMinutes(LEASE_MINUTES);
        return outboxMapper.update(null, new LambdaUpdateWrapper<OutletStockOutbox>()
                .set(OutletStockOutbox::getNextRetryTime, leaseUntil)
                .eq(OutletStockOutbox::getId, box.getId())
                .eq(OutletStockOutbox::getStatus, OutletStockOutbox.STATUS_PENDING)
                .and(wrapper -> wrapper.isNull(OutletStockOutbox::getNextRetryTime)
                        .or().le(OutletStockOutbox::getNextRetryTime, LocalDateTime.now()))
        ) > 0;
    }

    /**
     * 记录一次投递失败：未超限按指数退避推迟，超限置「发送失败」待人工处理。
     */
    private void markRetry(OutletStockOutbox box, String errorMsg) {
        int retried = (box.getRetryCount() == null ? 0 : box.getRetryCount()) + 1;
        LocalDateTime now = LocalDateTime.now();
        int status;
        LocalDateTime nextRetryTime;
        if (retried >= MAX_RETRY_COUNT) {
            status = OutletStockOutbox.STATUS_FAILED;
            nextRetryTime = null;
            log.error("[库存待发箱] 事件 {} 重试 {} 次仍未成功，转人工处理", box.getEventId(), retried);
        } else {
            status = OutletStockOutbox.STATUS_PENDING;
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
