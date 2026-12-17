package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.SignConfirmRequestDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.SignCompensation;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskSignStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.mapper.SignCompensationMapper;
import com.itxinfei.logistics.service.ISignConfirmService;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import com.itxinfei.logistics.service.ITransportOrderService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 签收跨服务补偿实现（C2）
 *
 * <p>事务边界刻意如此划分：运单与派件任务属 work 本地表，和消息行同一事务，
 * 任一失败整体回滚（不留半成功）；订单属 oms，只能在本地提交后中继，
 * 失败不回滚本地，转为消息待中继而由定时任务重放。</p>
 *
 * <p>三段全部幂等：运单/派件任务只在状态真正变化时走状态机（work 侧口径），
 * 重复写入同一终态不会二次校验；订单同一状态重复写入同样不触发流转校验。</p>
 */
@Slf4j
@Service
public class SignConfirmServiceImpl implements ISignConfirmService {

    /** 开关：默认关闭，关闭时不建消息、不写任何表，BFF 走原有三段 Feign 写 */
    @Value("${sign.compensation.enabled:false}")
    private boolean enabled;

    /** 最大重试次数，超过置 FAILED 等人工介入 */
    @Value("${sign.compensation.max-retry:10}")
    private int maxRetry;

    /** 重试间隔（秒），同时作为创建消息后的首轮等待窗口 */
    @Value("${sign.compensation.retry-delay-seconds:120}")
    private int retryDelaySeconds;

    /** 单轮扫描条数 */
    @Value("${sign.compensation.batch-size:50}")
    private int batchSize;

    @Autowired
    private SignCompensationMapper signCompensationMapper;

    @Autowired
    private ITransportOrderService transportOrderService;

    @Autowired
    private ITaskPickupDispatchService taskPickupDispatchService;

    @Autowired
    private OrderFeign orderFeign;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result confirm(SignConfirmRequestDTO request) {
        if (!enabled) {
            // 关闭态零副作用：连消息都不建，保持原有行为
            log.warn("[签收补偿] 开关关闭，拒绝内部确认调用 signNo={}", request == null ? null : request.getSignNo());
            return Result.error(400, "签收补偿未启用");
        }
        String invalid = validate(request);
        if (invalid != null) {
            return Result.error(400, invalid);
        }

        SignCompensation message = findBySignNo(request.getSignNo());
        if (message != null && SignCompensation.STATUS_DONE == message.getStatus()) {
            // 幂等：已完成的消息直接返回成功，不再重复写入
            log.info("[签收补偿] 重复请求命中已完成消息，直接返回成功 signNo={}", request.getSignNo());
            return Result.ok();
        }
        if (message == null) {
            message = newMessage(request);
            try {
                signCompensationMapper.insert(message);
            } catch (DuplicateKeyException e) {
                // 并发重复提交：唯一索引兜底，回查后按已有消息继续
                message = findBySignNo(request.getSignNo());
                if (message == null) {
                    return Result.error(500, "签收补偿登记失败");
                }
                if (SignCompensation.STATUS_DONE == message.getStatus()) {
                    return Result.ok();
                }
            }
        } else {
            refreshSnapshot(message, request);
            signCompensationMapper.updateById(message);
        }

        // ① 运单签收（work 本地）
        applyTransportOrder(message);
        // ③ 派件任务妥投（work 本地）：与运单同事务，任一失败由事务整体回滚
        applyPickupTask(message);

        // ② 订单签收（oms 跨服务）：本地已提交，中继失败只登记待重试，不回滚
        String relayError = relayOrder(message);
        if (relayError == null) {
            markDone(message);
            log.info("[签收补偿] 三段写完成 signNo={}, orderId={}", message.getSignNo(), message.getOrderId());
            return Result.ok();
        }
        markRetry(message, relayError);
        log.warn("[签收补偿] 订单中继失败，已登记补偿重试 signNo={}, orderId={}, err={}",
                message.getSignNo(), message.getOrderId(), relayError);
        return Result.error(500, "订单状态更新失败（已登记补偿，将自动重试）");
    }

    @Override
    public int retryPending() {
        if (!enabled) {
            return 0;
        }
        List<SignCompensation> pending = signCompensationMapper.selectList(
                new LambdaQueryWrapper<SignCompensation>()
                        .in(SignCompensation::getStatus, SignCompensation.STATUS_PENDING, SignCompensation.STATUS_FAILED)
                        .le(SignCompensation::getNextRetryTime, LocalDateTime.now())
                        .lt(SignCompensation::getRetryCount, maxRetry)
                        .orderByAsc(SignCompensation::getId)
                        .last("LIMIT " + Math.max(1, batchSize)));
        int done = 0;
        for (SignCompensation message : pending) {
            try {
                // 重放三段（全部幂等）：本地两段先补齐，再中继订单
                applyTransportOrder(message);
                applyPickupTask(message);
                String relayError = relayOrder(message);
                if (relayError == null) {
                    markDone(message);
                    done++;
                    log.info("[签收补偿] 重试成功 signNo={}", message.getSignNo());
                } else {
                    markRetry(message, relayError);
                }
            } catch (Exception e) {
                log.error("[签收补偿] 重试异常 signNo={}", message.getSignNo(), e);
                markRetry(message, e.getMessage());
            }
        }
        return done;
    }

    /**
     * 运单签收：目标终态写入，依赖 work 侧「状态未变不校验」的幂等口径
     */
    private void applyTransportOrder(SignCompensation message) {
        TransportOrder update = new TransportOrder();
        update.setId(message.getTransportOrderId());
        update.setStatus(isSigned(message) ? TransportOrderStatus.RECEIVED.getCode()
                : TransportOrderStatus.REJECTED.getCode());
        update.setUpdateTime(LocalDateTime.now());
        if (!transportOrderService.updateById(update)) {
            throw new XfException("运单状态更新失败");
        }
    }

    /**
     * 派件任务妥投：写 COMPLETED + sign_status + 凭证；重复写入同一状态幂等
     */
    private void applyPickupTask(SignCompensation message) {
        TaskPickupDispatch update = new TaskPickupDispatch();
        update.setId(message.getTaskId());
        update.setStatus(PickupDispatchTaskStatus.COMPLETED.getCode());
        update.setSignStatus(isSigned(message) ? PickupDispatchTaskSignStatus.RECEIVED.getCode()
                : PickupDispatchTaskSignStatus.REJECTION.getCode());
        LocalDateTime now = LocalDateTime.now();
        update.setActualEndTime(now);
        update.setConfirmTime(now);
        update.setSignPictures(message.getSignPictures());
        update.setSignSignature(message.getSignSignature());
        update.setSignRemark(message.getSignRemark());
        update.setUpdateTime(now);
        if (!taskPickupDispatchService.updateById(update)) {
            throw new XfException("派件任务状态更新失败");
        }
    }

    /**
     * 订单签收中继（oms）
     *
     * @return null=成功；非 null=失败原因（不抛异常，交由调用方登记重试）
     */
    private String relayOrder(SignCompensation message) {
        try {
            OrderDTO update = new OrderDTO();
            update.setId(message.getOrderId());
            update.setStatus(isSigned(message) ? OrderStatus.RECEIVED.getCode()
                    : OrderStatus.REJECTION.getCode());
            OrderDTO result = orderFeign.updateById(message.getOrderId(), update);
            // Feign 会把 oms 的业务错误体反序列化成空 DTO：必须按 id 判空
            if (result == null || result.getId() == null) {
                return "订单状态更新未生效";
            }
            return null;
        } catch (Exception e) {
            return "订单状态更新异常: " + e.getMessage();
        }
    }

    private SignCompensation findBySignNo(String signNo) {
        return signCompensationMapper.selectOne(new LambdaQueryWrapper<SignCompensation>()
                .eq(SignCompensation::getSignNo, signNo));
    }

    private SignCompensation newMessage(SignConfirmRequestDTO request) {
        SignCompensation message = new SignCompensation();
        message.setSignNo(request.getSignNo());
        message.setStatus(SignCompensation.STATUS_PENDING);
        message.setRetryCount(0);
        // 首轮等待窗口：给 BFF 完成同一次请求的时间，避免定时任务与首轮并发重放
        message.setNextRetryTime(LocalDateTime.now().plusSeconds(Math.max(1, retryDelaySeconds)));
        message.setCreateTime(LocalDateTime.now());
        refreshSnapshot(message, request);
        return message;
    }

    private void refreshSnapshot(SignCompensation message, SignConfirmRequestDTO request) {
        message.setOrderId(request.getOrderId());
        message.setTransportOrderId(request.getTransportOrderId());
        message.setTaskId(request.getTaskId());
        message.setSigned(Boolean.TRUE.equals(request.getSigned()));
        message.setSettlementMode(request.getSettlementMode());
        message.setOperatorId(request.getOperatorId());
        message.setSignPictures(request.getSignPictures());
        message.setSignSignature(request.getSignSignature());
        message.setSignRemark(request.getSignRemark());
        message.setUpdateTime(LocalDateTime.now());
    }

    private void markDone(SignCompensation message) {
        message.setStatus(SignCompensation.STATUS_DONE);
        message.setRetryCount(0);
        message.setNextRetryTime(null);
        message.setLastError(null);
        message.setUpdateTime(LocalDateTime.now());
        signCompensationMapper.updateById(message);
    }

    private void markRetry(SignCompensation message, String error) {
        int retried = (message.getRetryCount() == null ? 0 : message.getRetryCount()) + 1;
        message.setRetryCount(retried);
        message.setStatus(retried >= maxRetry ? SignCompensation.STATUS_FAILED : SignCompensation.STATUS_PENDING);
        message.setNextRetryTime(LocalDateTime.now().plusSeconds(Math.max(1, retryDelaySeconds)));
        message.setLastError(StringUtils.abbreviate(error, 500));
        message.setUpdateTime(LocalDateTime.now());
        signCompensationMapper.updateById(message);
    }

    private boolean isSigned(SignCompensation message) {
        return Boolean.TRUE.equals(message.getSigned());
    }

    /**
     * 入参校验：缺任何一个关联ID都无法保证三段一致，直接拒绝而不是猜测
     */
    private String validate(SignConfirmRequestDTO request) {
        if (request == null) {
            return "签收请求不能为空";
        }
        if (StringUtils.isBlank(request.getSignNo())) {
            return "签收幂等键不能为空";
        }
        if (StringUtils.isBlank(request.getOrderId())) {
            return "订单ID不能为空";
        }
        if (request.getTransportOrderId() == null) {
            return "运单ID不能为空";
        }
        if (request.getTaskId() == null) {
            return "派件任务ID不能为空";
        }
        return null;
    }
}
