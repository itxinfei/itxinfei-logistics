package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.DTO.SignApplyDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantResolver;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.WorkSignCompensation;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskSignStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.mapper.WorkSignCompensationMapper;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import com.itxinfei.logistics.service.ITransportOrderService;
import com.itxinfei.logistics.service.IWorkSignCompensationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 妥投本地消息补偿服务实现（C2 / SIG-006）。
 *
 * <p>执行顺序与历史 BFF 三连写保持一致：运单 → 订单 → 派件任务；每一步都可重入
 * （执行前读当前状态，已达目标即跳过），因此失败后从断点续跑不会造成重复写入或状态倒退。
 * 唯一跨服务调用是订单（oms 内部端点 {@code /order/internal/{id}/sign}，自身幂等），
 * 其余两布都是本库写。</p>
 *
 * <p>多实例并发用「租约」防重：领取一行时把 {@code next_retry_time} 原子后推
 * （WHERE 条件含「已到期」），同一行同一时刻只有一个实例能抢到；实例崩溃后租约到期
 * （5 分钟）可被重新领取。</p>
 *
 * @author itxinfei
 * @since 2026-12-18
 */
@Slf4j
@Service
public class WorkSignCompensationServiceImpl implements IWorkSignCompensationService {

    /**
     * 补偿重试上限，超限置「失败待人工」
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
     * 单次补偿扫描条数上限
     */
    private static final int SCAN_LIMIT = 50;

    /**
     * 移动端上报的签收采集时间格式（yyyy-MM-dd HH:mm:ss）
     */
    private static final DateTimeFormatter SIGN_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 领取租约时长（分钟）：实例崩溃后最多这么久被重新领取
     */
    private static final long LEASE_MINUTES = 5L;

    /**
     * oms 终态冲突业务码（不可重试）
     */
    private static final int CODE_CONFLICT = 409;

    @Autowired
    private WorkSignCompensationMapper signCompensationMapper;

    @Autowired
    private ITransportOrderService transportOrderService;

    @Autowired
    private ITaskPickupDispatchService taskPickupDispatchService;

    @Autowired
    private OrderFeign orderFeign;

    @Override
    public void apply(SignApplyDTO dto) {
        if (dto == null || StringUtils.isBlank(dto.getRequestNo())
                || StringUtils.isBlank(dto.getOrderId()) || dto.getTransportOrderId() == null
                || dto.getTaskId() == null || dto.getSigned() == null) {
            throw new XfException("签收编排参数不完整", 400);
        }
        String requestNo = dto.getRequestNo().trim();
        Long tenantId = TenantResolver.getTenantId();

        WorkSignCompensation row = selectByRequestNo(tenantId, requestNo);
        if (row == null) {
            row = newRow(dto, requestNo, tenantId);
            try {
                signCompensationMapper.insert(row);
            } catch (DuplicateKeyException dup) {
                // 并发下同键抢插：复用已存在行继续处理
                row = selectByRequestNo(tenantId, requestNo);
                if (row == null) {
                    throw dup;
                }
                log.info("[签收补偿] 并发提交命中同一单据，复用原记录: requestNo={}", requestNo);
            }
        }

        if (row.getStatus() != null && row.getStatus() == WorkSignCompensation.STATUS_SUCCESS) {
            return; // 幂等：已成功，重复提交直接返回
        }
        if (row.getStatus() != null && row.getStatus() == WorkSignCompensation.STATUS_FAILED) {
            throw new XfException("该签收单多次自动补偿仍失败，请人工核对三方状态后处理", 500);
        }

        try {
            runSteps(row);
        } catch (SignStepException e) {
            persistFailure(row, e);
            if (!e.isRetryable()) {
                throw new XfException(e.getMessage(), 500);
            }
            log.warn("[签收补偿] 首次执行未走完，已登记补偿: requestNo={}, 断点step={}, msg={}",
                    requestNo, row.getStep(), e.getMessage());
            throw new XfException("签收已受理，正在确认三方状态，请稍后查看结果", 500);
        }
    }

    @Override
    public int retryPending() {
        LocalDateTime now = LocalDateTime.now();
        List<WorkSignCompensation> pending = signCompensationMapper.selectList(
                new LambdaQueryWrapper<WorkSignCompensation>()
                        .eq(WorkSignCompensation::getStatus, WorkSignCompensation.STATUS_PENDING)
                        .and(wrapper -> wrapper.isNull(WorkSignCompensation::getNextRetryTime)
                                .or().le(WorkSignCompensation::getNextRetryTime, now))
                        .orderByAsc(WorkSignCompensation::getId)
                        .last("limit " + SCAN_LIMIT));
        if (pending.isEmpty()) {
            return 0;
        }
        int ok = 0;
        for (WorkSignCompensation row : pending) {
            if (!claim(row)) {
                continue;
            }
            // 补偿线程没有请求头：显式绑定行租户，本地写与对 oms 的 Feign 调用都按该租户走
            TenantContextHolder.setTenantId(row.getTenantId());
            try {
                runSteps(row);
                ok++;
            } catch (SignStepException e) {
                persistFailure(row, e);
                log.warn("[签收补偿] 续跑未完成: requestNo={}, 断点step={}, retry={}, msg={}",
                        row.getRequestNo(), row.getStep(), row.getRetryCount(), e.getMessage());
            } catch (Exception e) {
                persistFailure(row, new SignStepException("补偿执行异常：" + e.getMessage(), true));
                log.error("[签收补偿] 续跑异常: requestNo={}", row.getRequestNo(), e);
            } finally {
                TenantContextHolder.clear();
            }
        }
        if (ok > 0) {
            log.info("[签收补偿] 本轮扫描 {} 条，完成 {} 条", pending.size(), ok);
        }
        return ok;
    }

    /**
     * 按步骤游标推进三方写；每步成功后落库游标，失败抛 {@link SignStepException}（含是否可重试）。
     */
    private void runSteps(WorkSignCompensation row) throws SignStepException {
        boolean signed = Integer.valueOf(1).equals(row.getSigned());

        if (row.getStep() == null || row.getStep() < WorkSignCompensation.STEP_TRANSPORT_ORDER) {
            stepTransportOrder(row, signed);
        }
        if (row.getStep() == null || row.getStep() < WorkSignCompensation.STEP_ORDER) {
            stepOrder(row, signed);
        }
        if (row.getStep() == null || row.getStep() < WorkSignCompensation.STEP_TASK) {
            stepTask(row, signed);
        }

        LocalDateTime now = LocalDateTime.now();
        row.setStatus(WorkSignCompensation.STATUS_SUCCESS);
        row.setErrorMsg(null);
        row.setNextRetryTime(null);
        row.setFinishTime(now);
        row.setUpdateTime(now);
        signCompensationMapper.updateById(row);
        log.info("[签收补偿] 三方状态已一致: requestNo={}, orderId={}, taskId={}, signed={}",
                row.getRequestNo(), row.getOrderId(), row.getTaskId(), signed);
    }

    /**
     * 第 1 步：运单状态 → 已签收(5)/拒收(6)。
     */
    private void stepTransportOrder(WorkSignCompensation row, boolean signed) throws SignStepException {
        TransportOrder order = transportOrderService.getById(row.getTransportOrderId());
        if (order == null) {
            throw new SignStepException("运单不存在：" + row.getTransportOrderId(), false);
        }
        Integer target = signed ? TransportOrderStatus.RECEIVED.getCode() : TransportOrderStatus.REJECTED.getCode();
        Integer current = order.getStatus();
        if (current != null && target == current.intValue()) {
            markStep(row, WorkSignCompensation.STEP_TRANSPORT_ORDER);
            return;
        }
        // 已在与本次相反的终态：状态机不可能放行，直接判不可重试，避免耗满补偿次数
        if (TransportOrderStatus.RECEIVED.getCode().equals(current)
                || TransportOrderStatus.REJECTED.getCode().equals(current)) {
            throw new SignStepException("运单已是终态[" + current + "]，不能改为" + (signed ? "已签收" : "拒收"), false);
        }
        TransportOrder update = new TransportOrder();
        update.setId(order.getId());
        update.setStatus(target);
        boolean ok = transportOrderService.updateById(update);
        if (!ok) {
            throw new SignStepException("运单状态流转失败（当前[" + current + "]→[" + target + "]）", true);
        }
        markStep(row, WorkSignCompensation.STEP_TRANSPORT_ORDER);
    }

    /**
     * 第 2 步：订单状态推进到 已签收(10)/拒收(11)（oms 内部端点，幂等；终态冲突 409 不可重试）。
     */
    private void stepOrder(WorkSignCompensation row, boolean signed) throws SignStepException {
        Map<String, Object> body = new HashMap<>(2);
        body.put("signed", signed);
        Result result;
        try {
            result = orderFeign.signForDelivery(row.getOrderId(), body);
        } catch (Exception e) {
            throw new SignStepException("订单状态调用异常：" + e.getMessage(), true);
        }
        if (result == null) {
            throw new SignStepException("订单服务无响应", true);
        }
        int code = parseCode(result);
        if (code != 0) {
            String msg = String.valueOf(result.get("msg"));
            throw new SignStepException("订单状态写入失败（code=" + code + ", msg=" + msg + "）", code != CODE_CONFLICT);
        }
        markStep(row, WorkSignCompensation.STEP_ORDER);
    }

    /**
     * 第 3 步：派件任务置已完成并固化签收/拒收凭证。
     */
    private void stepTask(WorkSignCompensation row, boolean signed) throws SignStepException {
        TaskPickupDispatch task = taskPickupDispatchService.getById(row.getTaskId());
        if (task == null) {
            throw new SignStepException("派件任务不存在：" + row.getTaskId(), false);
        }
        // C20 部分签收：签收态且 0<实收<计划 → PARTIAL_RECEIVED；否则维持全签/拒收
        boolean partial = signed
                && row.getReceivedCount() != null && row.getReceivedCount() > 0
                && row.getPlanQuantity() != null && row.getPlanQuantity() > 0
                && row.getReceivedCount() < row.getPlanQuantity();
        int signTarget;
        if (!signed) {
            signTarget = PickupDispatchTaskSignStatus.REJECTION.getCode();
        } else if (partial) {
            signTarget = PickupDispatchTaskSignStatus.PARTIAL_RECEIVED.getCode();
        } else {
            signTarget = PickupDispatchTaskSignStatus.RECEIVED.getCode();
        }
        // 幂等预检：已完成且签收标记一致时不重复写（避免刷新时间戳/覆盖凭证）
        if (PickupDispatchTaskStatus.COMPLETED.getCode().equals(task.getStatus())
                && Integer.valueOf(signTarget).equals(task.getSignStatus())) {
            markStep(row, WorkSignCompensation.STEP_TASK);
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        TaskPickupDispatch update = new TaskPickupDispatch();
        update.setId(task.getId());
        update.setStatus(PickupDispatchTaskStatus.COMPLETED.getCode());
        update.setSignStatus(signTarget);
        update.setActualEndTime(now);
        update.setConfirmTime(now);
        update.setSignPictures(StringUtils.trimToNull(row.getSignPictures()));
        update.setSignSignature(StringUtils.trimToNull(row.getSignSignature()));
        update.setSignRemark(StringUtils.trimToNull(row.getSignRemark()));
        // 坐标/采集时间随凭证一并发任务表（选填，缺失不覆盖既有值）
        update.setSignLng(StringUtils.trimToNull(row.getSignLng()));
        update.setSignLat(StringUtils.trimToNull(row.getSignLat()));
        update.setSignTime(row.getSignTime());
        // C20 部分签收写数量/原因/时间（全签/拒收不写，避免覆盖既有值）
        if (partial) {
            update.setPlanQuantity(row.getPlanQuantity());
            update.setReceivedCount(row.getReceivedCount());
            update.setPartialReason(StringUtils.trimToNull(row.getPartialReason()));
            update.setPartialSignTime(now);
        }
        boolean ok = taskPickupDispatchService.updateById(update);
        if (!ok) {
            throw new SignStepException("派件任务状态流转失败（当前[" + task.getStatus() + "]）", true);
        }
        markStep(row, WorkSignCompensation.STEP_TASK);
    }

    /**
     * 记录失败：累加次数，未超限进入退避待处理，超限置「失败待人工」。
     */
    private void persistFailure(WorkSignCompensation row, SignStepException e) {
        int retry = (row.getRetryCount() == null ? 0 : row.getRetryCount()) + 1;
        LocalDateTime now = LocalDateTime.now();
        row.setRetryCount(retry);
        row.setErrorMsg(truncate(e.getMessage()));
        row.setUpdateTime(now);
        if (!e.isRetryable() || retry >= MAX_RETRY_COUNT) {
            // 确定性失败（oms 终态冲突 / 运单相反终态 / 单据不存在）或重试超限：直接转人工，不再占用补偿轮次
            row.setStatus(WorkSignCompensation.STATUS_FAILED);
            row.setNextRetryTime(null);
            log.error("[签收补偿] 转人工处理: requestNo={}, orderId={}, 断点step={}, retryable={}, msg={}",
                    row.getRequestNo(), row.getOrderId(), row.getStep(), e.isRetryable(), e.getMessage());
        } else {
            row.setStatus(WorkSignCompensation.STATUS_PENDING);
            row.setNextRetryTime(now.plusSeconds(backoffSeconds(retry)));
        }
        signCompensationMapper.updateById(row);
    }

    /**
     * 抢占执行权：把到期的待处理行的 next_retry_time 原子后推为租约，抢不到说明别的实例在处理。
     */
    private boolean claim(WorkSignCompensation row) {
        LocalDateTime leaseUntil = LocalDateTime.now().plusMinutes(LEASE_MINUTES);
        return signCompensationMapper.update(null, new LambdaUpdateWrapper<WorkSignCompensation>()
                .set(WorkSignCompensation::getNextRetryTime, leaseUntil)
                .eq(WorkSignCompensation::getId, row.getId())
                .eq(WorkSignCompensation::getStatus, WorkSignCompensation.STATUS_PENDING)
                .and(wrapper -> wrapper.isNull(WorkSignCompensation::getNextRetryTime)
                        .or().le(WorkSignCompensation::getNextRetryTime, LocalDateTime.now()))
        ) > 0;
    }

    private void markStep(WorkSignCompensation row, int step) {
        row.setStep(step);
        row.setUpdateTime(LocalDateTime.now());
        signCompensationMapper.updateById(row);
    }

    private WorkSignCompensation newRow(SignApplyDTO dto, String requestNo, Long tenantId) {
        LocalDateTime now = LocalDateTime.now();
        WorkSignCompensation row = new WorkSignCompensation();
        row.setTenantId(tenantId);
        row.setRequestNo(requestNo);
        row.setOrderId(dto.getOrderId().trim());
        row.setTransportOrderId(dto.getTransportOrderId());
        row.setTaskId(dto.getTaskId());
        row.setSigned(Boolean.TRUE.equals(dto.getSigned()) ? 1 : 0);
        row.setSignPictures(dto.getSignPictures());
        row.setSignSignature(dto.getSignSignature());
        row.setSignRemark(dto.getSignRemark());
        row.setSignLng(StringUtils.trimToNull(dto.getSignLng()));
        row.setSignLat(StringUtils.trimToNull(dto.getSignLat()));
        row.setSignTime(parseSignTime(dto.getSignTime()));
        row.setCourierId(dto.getCourierId());
        // C20 部分签收透传列（无则 null，stepTask 不判部分）
        row.setPlanQuantity(dto.getPlanQuantity());
        row.setReceivedCount(dto.getReceivedCount());
        row.setPartialReason(dto.getPartialReason());
        row.setStatus(WorkSignCompensation.STATUS_PENDING);
        row.setStep(WorkSignCompensation.STEP_NONE);
        row.setRetryCount(0);
        row.setNextRetryTime(now);
        row.setCreateTime(now);
        row.setUpdateTime(now);
        return row;
    }

    private WorkSignCompensation selectByRequestNo(Long tenantId, String requestNo) {
        // 唯一键是 (tenant_id, request_no)，这里必须显式带租户：表已 ignoreTable 不参与线程级过滤
        return signCompensationMapper.selectOne(new LambdaQueryWrapper<WorkSignCompensation>()
                .eq(WorkSignCompensation::getTenantId, tenantId)
                .eq(WorkSignCompensation::getRequestNo, requestNo)
                .last("limit 1"));
    }

    private int parseCode(Result result) {
        Object code = result.get("code");
        if (code instanceof Number number) {
            return number.intValue();
        }
        return code == null ? -1 : Integer.parseInt(String.valueOf(code));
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

    /**
     * 解析移动端上报的签收采集时间（yyyy-MM-dd HH:mm:ss）。
     * 空值或格式非法一律返回 null——采集时间是留痕信息，缺失不应阻断妥投主流程。
     */
    private LocalDateTime parseSignTime(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        try {
            return LocalDateTime.parse(text.trim(), SIGN_TIME_FORMATTER);
        } catch (Exception e) {
            log.warn("[签收补偿] 采集时间格式非法，已忽略: {}", text);
            return null;
        }
    }

    /**
     * 步骤执行失败：message + 是否值得补偿重试（终态冲突等确定性错误不重试）。
     */
    private static class SignStepException extends Exception {

        private static final long serialVersionUID = 1L;

        private final boolean retryable;

        SignStepException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        boolean isRetryable() {
            return retryable;
        }
    }
}
