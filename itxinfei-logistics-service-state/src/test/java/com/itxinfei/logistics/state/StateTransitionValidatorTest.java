package com.itxinfei.logistics.state;

import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.PayRefundApplyStatus;
import com.itxinfei.logistics.enums.exception.ComplaintStatus;
import com.itxinfei.logistics.enums.exception.ExceptionClaimStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态机流转校验单元测试
 *
 * <p>覆盖订单/运单(状态+调度)/运输任务四张流转图的关键路径与非法跳变拦截。</p>
 */
public class StateTransitionValidatorTest {

    private StateTransitionValidator validator;

    @BeforeEach
    public void setUp() {
        validator = new StateTransitionValidator();
    }

    // ==================== 订单状态机 ====================

    @Test
    public void testOrderNormalFlow() {
        // 待取件 → 已取件
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.PENDING.getCode(), OrderStatus.PICKED_UP.getCode()));
        // 已取件 → 网点入库
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.PICKED_UP.getCode(), OrderStatus.OUTLETS_WAREHOUSE.getCode()));
        // 网点自寄 → 网点入库（自寄交件）
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.OUTLETS_SINCE_SENT.getCode(), OrderStatus.OUTLETS_WAREHOUSE.getCode()));
        // 网点入库 → 待装车
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.OUTLETS_WAREHOUSE.getCode(), OrderStatus.FOR_LOADING.getCode()));
        // 待装车 → 运输中
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.FOR_LOADING.getCode(), OrderStatus.IN_TRANSIT.getCode()));
        // 运输中 → 网点出库
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.IN_TRANSIT.getCode(), OrderStatus.OUTLETS_EX_WAREHOUSE.getCode()));
        // 运输中 → 中转网点入库（到达中转场回库，等待下一段派单）
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.IN_TRANSIT.getCode(), OrderStatus.OUTLETS_WAREHOUSE.getCode()));
        // 网点出库 → 派送中（接件直接进入派送）
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.OUTLETS_EX_WAREHOUSE.getCode(), OrderStatus.DISPATCHING.getCode()));
        // 派送中 → 已签收 / 拒收
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.DISPATCHING.getCode(), OrderStatus.RECEIVED.getCode()));
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.DISPATCHING.getCode(), OrderStatus.REJECTION.getCode()));
    }

    @Test
    public void testOrderIllegalJumpRejected() {
        // 待取件 → 网点入库：跳变，应拦截
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.PENDING.getCode(), OrderStatus.OUTLETS_WAREHOUSE.getCode()));
        // 已取件 → 派送中：跳变，应拦截
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.PICKED_UP.getCode(), OrderStatus.DISPATCHING.getCode()));
        // 待装车 → 已签收：跳变，应拦截
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.FOR_LOADING.getCode(), OrderStatus.RECEIVED.getCode()));
    }

    @Test
    public void testOrderTerminalStatesLocked() {
        // 已签收 / 已取消：终态，不允许任何流出
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.RECEIVED.getCode(), OrderStatus.DISPATCHING.getCode()));
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.CANCELLED.getCode(), OrderStatus.PENDING.getCode()));
        // 拒收仅允许 → 派送中（K1 退回自提点），其余一律拦截
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.REJECTION.getCode(), OrderStatus.PICKED_UP.getCode()));
        assertFalse(validator.validateOrderStatusTransition(
            OrderStatus.REJECTION.getCode(), OrderStatus.RECEIVED.getCode()));
    }

    @Test
    public void testRejectionCanReturnToDispatching() {
        // K1《107》§SPEC-3.3：拒收件退回自提点，订单 11→9 派送中（唯一回退边）
        assertTrue(validator.validateOrderStatusTransition(
            OrderStatus.REJECTION.getCode(), OrderStatus.DISPATCHING.getCode()));
    }

    @Test
    public void testOrderNullStatusRejected() {
        assertFalse(validator.validateOrderStatusTransition(null, OrderStatus.PICKED_UP.getCode()));
        assertFalse(validator.validateOrderStatusTransition(OrderStatus.PENDING.getCode(), null));
    }

    // ==================== 运单状态机 ====================

    @Test
    public void testTransportOrderNormalFlow() {
        // 新建 → 已装车 → 到达 → 到达终端网点 → 已签收
        assertTrue(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.CREATED.getCode(), TransportOrderStatus.LOADED.getCode()));
        assertTrue(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.LOADED.getCode(), TransportOrderStatus.ARRIVED.getCode()));
        assertTrue(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.LOADED.getCode(), TransportOrderStatus.ARRIVED_END.getCode()));
        assertTrue(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.ARRIVED.getCode(), TransportOrderStatus.ARRIVED_END.getCode()));
        assertTrue(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.ARRIVED_END.getCode(), TransportOrderStatus.RECEIVED.getCode()));
    }

    @Test
    public void testTransportOrderIllegalFlowRejected() {
        // 新建 → 到达：跳变（必须先装车），应拦截
        assertFalse(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.CREATED.getCode(), TransportOrderStatus.ARRIVED.getCode()));
        // 已签收 → 拒收：终态互转，应拦截
        assertFalse(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.RECEIVED.getCode(), TransportOrderStatus.REJECTED.getCode()));
        // 到达 → 已签收：跳变（必须先到达终端网点），应拦截
        assertFalse(validator.validateTransportOrderStatusTransition(
            TransportOrderStatus.ARRIVED.getCode(), TransportOrderStatus.RECEIVED.getCode()));
    }

    // ==================== 运单调度状态机 ====================

    @Test
    public void testTransportOrderSchedulingFlow() {
        // 待调度 → 已调度
        assertTrue(validator.validateTransportOrderSchedulingTransition(
            TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode(),
            TransportOrderSchedulingStatus.SCHEDULED.getCode()));
        // 待调度 → 未匹配到线路：不允许（待调度只能直接调度成功）
        assertFalse(validator.validateTransportOrderSchedulingTransition(
            TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode(),
            TransportOrderSchedulingStatus.NO_MATCH_TRANSPORTLINE.getCode()));
        // 未匹配到线路 → 已调度（允许重新调度）
        assertTrue(validator.validateTransportOrderSchedulingTransition(
            TransportOrderSchedulingStatus.NO_MATCH_TRANSPORTLINE.getCode(),
            TransportOrderSchedulingStatus.SCHEDULED.getCode()));
        // 已调度 → 待调度：回退，应拦截
        assertFalse(validator.validateTransportOrderSchedulingTransition(
            TransportOrderSchedulingStatus.SCHEDULED.getCode(),
            TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode()));
    }

    // ==================== 运输任务状态机 ====================

    @Test
    public void testTransportTaskFlow() {
        // 待执行 → 进行中 → 待确认 → 已完成
        assertTrue(validator.validateTransportTaskTransition(
            TransportTaskStatus.PENDING.getCode(), TransportTaskStatus.PROCESSING.getCode()));
        assertTrue(validator.validateTransportTaskTransition(
            TransportTaskStatus.PROCESSING.getCode(), TransportTaskStatus.CONFIRM.getCode()));
        assertTrue(validator.validateTransportTaskTransition(
            TransportTaskStatus.CONFIRM.getCode(), TransportTaskStatus.COMPLETED.getCode()));
        // 已完成 → 已取消：终态互转，应拦截
        assertFalse(validator.validateTransportTaskTransition(
            TransportTaskStatus.COMPLETED.getCode(), TransportTaskStatus.CANCELLED.getCode()));
    }

    // ==================== 取派件任务状态机（G-7 / D7）====================

    @Test
    public void testPickupDispatchTaskNormalFlow() {
        Integer pending = PickupDispatchTaskStatus.PENDING.getCode();
        Integer processing = PickupDispatchTaskStatus.PROCESSING.getCode();
        Integer confirm = PickupDispatchTaskStatus.CONFIRM.getCode();
        Integer completed = PickupDispatchTaskStatus.COMPLETED.getCode();
        Integer cancelled = PickupDispatchTaskStatus.CANCELLED.getCode();

        // 待执行 → 进行中 / 待确认 / 已完成 / 已取消（揽收直进待确认、交件直进已完成等真实路径）
        assertTrue(validator.validatePickupDispatchTaskTransition(pending, processing));
        assertTrue(validator.validatePickupDispatchTaskTransition(pending, confirm));
        assertTrue(validator.validatePickupDispatchTaskTransition(pending, completed));
        assertTrue(validator.validatePickupDispatchTaskTransition(pending, cancelled));
        // 进行中 → 待确认 / 已完成 / 已取消
        assertTrue(validator.validatePickupDispatchTaskTransition(processing, confirm));
        assertTrue(validator.validatePickupDispatchTaskTransition(processing, completed));
        assertTrue(validator.validatePickupDispatchTaskTransition(processing, cancelled));
        // 待确认 → 已完成 / 已取消（交件/妥投/取消）
        assertTrue(validator.validatePickupDispatchTaskTransition(confirm, completed));
        assertTrue(validator.validatePickupDispatchTaskTransition(confirm, cancelled));
    }

    @Test
    public void testPickupDispatchTaskCancelledCannotBeReactivated() {
        // G-7 核心场景：接件（handover）把 CANCELLED 置 CONFIRM，必须拦截
        assertFalse(validator.validatePickupDispatchTaskTransition(
            PickupDispatchTaskStatus.CANCELLED.getCode(), PickupDispatchTaskStatus.CONFIRM.getCode()));
        // 已取消 → 其余任何状态一律拦截
        assertFalse(validator.validatePickupDispatchTaskTransition(
            PickupDispatchTaskStatus.CANCELLED.getCode(), PickupDispatchTaskStatus.PENDING.getCode()));
        assertFalse(validator.validatePickupDispatchTaskTransition(
            PickupDispatchTaskStatus.CANCELLED.getCode(), PickupDispatchTaskStatus.COMPLETED.getCode()));
    }

    @Test
    public void testPickupDispatchTaskCompletedIsTerminal() {
        // 已完成 → 任何状态均拦截（含重复妥投导致的回退）
        assertFalse(validator.validatePickupDispatchTaskTransition(
            PickupDispatchTaskStatus.COMPLETED.getCode(), PickupDispatchTaskStatus.PENDING.getCode()));
        assertFalse(validator.validatePickupDispatchTaskTransition(
            PickupDispatchTaskStatus.COMPLETED.getCode(), PickupDispatchTaskStatus.CONFIRM.getCode()));
        assertFalse(validator.validatePickupDispatchTaskTransition(
            PickupDispatchTaskStatus.COMPLETED.getCode(), PickupDispatchTaskStatus.CANCELLED.getCode()));
    }

    @Test
    public void testPickupDispatchTaskIllegalJumpRejected() {
        // 未知状态码与空状态必须拦截
        assertFalse(validator.validatePickupDispatchTaskTransition(999999,
            PickupDispatchTaskStatus.CONFIRM.getCode()));
        assertFalse(validator.validatePickupDispatchTaskTransition(null,
            PickupDispatchTaskStatus.CONFIRM.getCode()));
    }

    @Test
    public void testGetAllowedNextPickupDispatchTaskStatuses() {
        Set<Integer> pendingNext = validator.getAllowedNextPickupDispatchTaskStatuses(
            PickupDispatchTaskStatus.PENDING.getCode());
        assertNotNull(pendingNext);
        assertEquals(4, pendingNext.size());
        assertTrue(pendingNext.contains(PickupDispatchTaskStatus.CONFIRM.getCode()));

        // 终态与未知状态返回空集合而非异常
        assertEquals(0, validator.getAllowedNextPickupDispatchTaskStatuses(
            PickupDispatchTaskStatus.CANCELLED.getCode()).size());
        assertEquals(0, validator.getAllowedNextPickupDispatchTaskStatuses(999999).size());
    }

    // ==================== 允许的下一个状态查询 ====================

    @Test
    public void testGetAllowedNextOrderStatuses() {
        Set<Integer> allowed = validator.getAllowedNextOrderStatuses(OrderStatus.PENDING.getCode());
        assertNotNull(allowed);
        assertTrue(allowed.contains(OrderStatus.PICKED_UP.getCode()));
        assertTrue(allowed.contains(OrderStatus.CANCELLED.getCode()));
        assertFalse(allowed.contains(OrderStatus.RECEIVED.getCode()));
    }

    @Test
    public void testGetAllowedNextUnknownStatus() {
        // 未知状态返回空集合而非异常
        Set<Integer> allowed = validator.getAllowedNextOrderStatuses(999999);
        assertNotNull(allowed);
        assertEquals(0, allowed.size());
    }

    // ==================== 配载方案状态机（C8《77》§6.3） ====================

    @Test
    public void testLoadPlanNormalFlow() {
        // 待人工 → 已确认
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.DRAFT.getCode(), LoadPlanStatus.CONFIRMED.getCode()));
        // 已确认 → 装车中 → 已封签 → 已发车 → 已卸车
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.CONFIRMED.getCode(), LoadPlanStatus.LOADING.getCode()));
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.LOADING.getCode(), LoadPlanStatus.SEALED.getCode()));
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.SEALED.getCode(), LoadPlanStatus.DEPARTED.getCode()));
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.DEPARTED.getCode(), LoadPlanStatus.UNLOADED.getCode()));
    }

    @Test
    public void testLoadPlanUnsealAndCancel() {
        // 发车前解封：已封签 → 装车中
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.SEALED.getCode(), LoadPlanStatus.LOADING.getCode()));
        // 取消：待人工/已确认/装车中 → 已取消
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.DRAFT.getCode(), LoadPlanStatus.CANCELLED.getCode()));
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.CONFIRMED.getCode(), LoadPlanStatus.CANCELLED.getCode()));
        assertTrue(validator.validateLoadPlanTransition(
            LoadPlanStatus.LOADING.getCode(), LoadPlanStatus.CANCELLED.getCode()));
    }

    @Test
    public void testLoadPlanIllegalJumpRejected() {
        // 待人工直接封签：跳变拦截（必须先装车）
        assertFalse(validator.validateLoadPlanTransition(
            LoadPlanStatus.DRAFT.getCode(), LoadPlanStatus.SEALED.getCode()));
        // 已封签直接到车：跳变拦截（必须经过已发车）
        assertFalse(validator.validateLoadPlanTransition(
            LoadPlanStatus.SEALED.getCode(), LoadPlanStatus.UNLOADED.getCode()));
        // 已发车不可解封回装车中
        assertFalse(validator.validateLoadPlanTransition(
            LoadPlanStatus.DEPARTED.getCode(), LoadPlanStatus.LOADING.getCode()));
        // 已卸车回退装车中：终态不可流出
        assertFalse(validator.validateLoadPlanTransition(
            LoadPlanStatus.UNLOADED.getCode(), LoadPlanStatus.LOADING.getCode()));
        // 已取消不可激活
        assertFalse(validator.validateLoadPlanTransition(
            LoadPlanStatus.CANCELLED.getCode(), LoadPlanStatus.CONFIRMED.getCode()));
    }

    @Test
    public void testGetAllowedNextLoadPlanStatuses() {
        Set<Integer> fromConfirmed = validator.getAllowedNextLoadPlanStatuses(LoadPlanStatus.CONFIRMED.getCode());
        assertTrue(fromConfirmed.contains(LoadPlanStatus.LOADING.getCode()));
        assertTrue(fromConfirmed.contains(LoadPlanStatus.CANCELLED.getCode()));
        assertFalse(fromConfirmed.contains(LoadPlanStatus.UNLOADED.getCode()));

        Set<Integer> fromDeparted = validator.getAllowedNextLoadPlanStatuses(LoadPlanStatus.DEPARTED.getCode());
        assertTrue(fromDeparted.contains(LoadPlanStatus.UNLOADED.getCode()));
        assertFalse(fromDeparted.contains(LoadPlanStatus.LOADING.getCode()));

        Set<Integer> fromTerminal = validator.getAllowedNextLoadPlanStatuses(LoadPlanStatus.UNLOADED.getCode());
        assertEquals(0, fromTerminal.size());
    }

    // ==================== 异常理赔状态机（EXC-01 卡 B / 《07》§11.8） ====================

    @Test
    public void testExceptionClaimNormalFlow() {
        Integer registered = ExceptionClaimStatus.REGISTERED.getCode();
        Integer confirmed = ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode();
        Integer compensated = ExceptionClaimStatus.COMPENSATED.getCode();
        Integer cancelled = ExceptionClaimStatus.CANCELLED.getCode();

        // 登记 → 已定责 → 已赔付
        assertTrue(validator.validateExceptionClaimTransition(registered, confirmed));
        assertTrue(validator.validateExceptionClaimTransition(confirmed, compensated));
        // 登记 → 已取消（未定责直接撤销）
        assertTrue(validator.validateExceptionClaimTransition(registered, cancelled));
    }

    @Test
    public void testExceptionClaimIllegalJumpRejected() {
        Integer registered = ExceptionClaimStatus.REGISTERED.getCode();
        Integer confirmed = ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode();
        Integer compensated = ExceptionClaimStatus.COMPENSATED.getCode();
        Integer cancelled = ExceptionClaimStatus.CANCELLED.getCode();

        // 登记 → 已赔付：跳变，跳过定责必须拦截
        assertFalse(validator.validateExceptionClaimTransition(registered, compensated));
        // 已定责 → 已取消：定责后只能赔付，不能撤单
        assertFalse(validator.validateExceptionClaimTransition(confirmed, cancelled));
        // 回退：已定责 → 登记
        assertFalse(validator.validateExceptionClaimTransition(confirmed, registered));
    }

    @Test
    public void testExceptionClaimTerminalStatesLocked() {
        Integer registered = ExceptionClaimStatus.REGISTERED.getCode();
        Integer confirmed = ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode();

        // 已赔付为终态，不可再改认定或恢复
        assertFalse(validator.validateExceptionClaimTransition(
            ExceptionClaimStatus.COMPENSATED.getCode(), registered));
        assertFalse(validator.validateExceptionClaimTransition(
            ExceptionClaimStatus.COMPENSATED.getCode(), confirmed));
        // 已取消不可激活
        assertFalse(validator.validateExceptionClaimTransition(
            ExceptionClaimStatus.CANCELLED.getCode(), registered));
    }

    @Test
    public void testExceptionClaimNullAndUnknownRejected() {
        assertFalse(validator.validateExceptionClaimTransition(null,
            ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode()));
        assertFalse(validator.validateExceptionClaimTransition(
            ExceptionClaimStatus.REGISTERED.getCode(), null));
        assertFalse(validator.validateExceptionClaimTransition(999999,
            ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode()));
    }

    @Test
    public void testGetAllowedNextExceptionClaimStatuses() {
        Set<Integer> fromRegistered = validator.getAllowedNextExceptionClaimStatuses(
            ExceptionClaimStatus.REGISTERED.getCode());
        assertEquals(2, fromRegistered.size());
        assertTrue(fromRegistered.contains(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode()));
        assertTrue(fromRegistered.contains(ExceptionClaimStatus.CANCELLED.getCode()));

        Set<Integer> fromConfirmed = validator.getAllowedNextExceptionClaimStatuses(
            ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode());
        assertEquals(1, fromConfirmed.size());
        assertTrue(fromConfirmed.contains(ExceptionClaimStatus.COMPENSATED.getCode()));

        // 终态与未知状态返回空集合而非异常
        assertEquals(0, validator.getAllowedNextExceptionClaimStatuses(
            ExceptionClaimStatus.COMPENSATED.getCode()).size());
        assertEquals(0, validator.getAllowedNextExceptionClaimStatuses(999999).size());
    }

    // ==================== 客服工单状态机（C19，六态 SUBMITTED/ACCEPTED/FAULT_CONFIRMED/COMPENSATED/CLOSED/REJECTED） ====================

    @Test
    public void testComplaintNormalFlow() {
        Integer submitted = ComplaintStatus.SUBMITTED.getCode();
        Integer accepted = ComplaintStatus.ACCEPTED.getCode();
        Integer faultConfirmed = ComplaintStatus.FAULT_CONFIRMED.getCode();
        Integer compensated = ComplaintStatus.COMPENSATED.getCode();
        Integer closed = ComplaintStatus.CLOSED.getCode();

        // 已提交 → 已受理 → 已定责 → 已赔付 → 已关闭
        assertTrue(validator.validateComplaintTransition(submitted, accepted));
        assertTrue(validator.validateComplaintTransition(accepted, faultConfirmed));
        assertTrue(validator.validateComplaintTransition(faultConfirmed, compensated));
        assertTrue(validator.validateComplaintTransition(compensated, closed));
        // 已定责 → 已关闭（未涉及赔付可直接关闭）
        assertTrue(validator.validateComplaintTransition(faultConfirmed, closed));
    }

    @Test
    public void testComplaintRejectBranches() {
        Integer submitted = ComplaintStatus.SUBMITTED.getCode();
        Integer accepted = ComplaintStatus.ACCEPTED.getCode();
        Integer rejected = ComplaintStatus.REJECTED.getCode();

        // 已提交 / 已受理 → 已驳回（C19 六态口径：受理后仍可驳回）
        assertTrue(validator.validateComplaintTransition(submitted, rejected));
        assertTrue(validator.validateComplaintTransition(accepted, rejected));
    }

    @Test
    public void testComplaintIllegalJumpRejected() {
        Integer submitted = ComplaintStatus.SUBMITTED.getCode();
        Integer accepted = ComplaintStatus.ACCEPTED.getCode();
        Integer faultConfirmed = ComplaintStatus.FAULT_CONFIRMED.getCode();
        Integer rejected = ComplaintStatus.REJECTED.getCode();

        // 已提交 → 已定责：跳过受理，拦截
        assertFalse(validator.validateComplaintTransition(submitted, faultConfirmed));
        // 回退：已受理 → 已提交
        assertFalse(validator.validateComplaintTransition(accepted, submitted));
        // 已定责 → 已驳回：定责后只能赔付/关闭，不能回头驳回
        assertFalse(validator.validateComplaintTransition(faultConfirmed, rejected));
    }

    @Test
    public void testComplaintTerminalStatesLocked() {
        Integer submitted = ComplaintStatus.SUBMITTED.getCode();
        Integer closed = ComplaintStatus.CLOSED.getCode();
        Integer rejected = ComplaintStatus.REJECTED.getCode();

        assertFalse(validator.validateComplaintTransition(closed, submitted));
        assertFalse(validator.validateComplaintTransition(rejected, submitted));
        assertFalse(validator.validateComplaintTransition(rejected, closed));
    }

    @Test
    public void testComplaintNullAndUnknownRejected() {
        assertFalse(validator.validateComplaintTransition(null, ComplaintStatus.ACCEPTED.getCode()));
        assertFalse(validator.validateComplaintTransition(ComplaintStatus.SUBMITTED.getCode(), null));
        assertFalse(validator.validateComplaintTransition(999999, ComplaintStatus.ACCEPTED.getCode()));
    }

    @Test
    public void testGetAllowedNextComplaintStatuses() {
        Set<Integer> fromSubmitted = validator.getAllowedNextComplaintStatuses(ComplaintStatus.SUBMITTED.getCode());
        assertEquals(2, fromSubmitted.size());
        assertTrue(fromSubmitted.contains(ComplaintStatus.ACCEPTED.getCode()));
        assertTrue(fromSubmitted.contains(ComplaintStatus.REJECTED.getCode()));

        // 终态与未知状态返回空集合而非异常
        assertEquals(0, validator.getAllowedNextComplaintStatuses(ComplaintStatus.CLOSED.getCode()).size());
        assertEquals(0, validator.getAllowedNextComplaintStatuses(ComplaintStatus.REJECTED.getCode()).size());
        assertEquals(0, validator.getAllowedNextComplaintStatuses(999999).size());
    }

    // ==================== 退款申请两级审批状态机（PAY-03《137》§四） ====================

    @Test
    public void testPayRefundApplyNormalFlow() {
        Integer pendingFirst = PayRefundApplyStatus.PENDING_FIRST.getStatus();
        Integer pendingFinal = PayRefundApplyStatus.PENDING_FINAL.getStatus();
        Integer approved = PayRefundApplyStatus.APPROVED.getStatus();
        Integer recorded = PayRefundApplyStatus.REFUND_RECORDED.getStatus();

        // 待初审 → 待终审 → 审批通过 → 已完成（线下退款已登记）
        assertTrue(validator.validatePayRefundApplyTransition(pendingFirst, pendingFinal));
        assertTrue(validator.validatePayRefundApplyTransition(pendingFinal, approved));
        assertTrue(validator.validatePayRefundApplyTransition(approved, recorded));
    }

    @Test
    public void testPayRefundApplyRejectAndCancelBranches() {
        Integer pendingFirst = PayRefundApplyStatus.PENDING_FIRST.getStatus();
        Integer pendingFinal = PayRefundApplyStatus.PENDING_FINAL.getStatus();
        Integer rejected = PayRefundApplyStatus.REJECTED.getStatus();
        Integer cancelled = PayRefundApplyStatus.CANCELLED.getStatus();

        // 两级均可驳回；两级均可作废（撤回在途申请）
        assertTrue(validator.validatePayRefundApplyTransition(pendingFirst, rejected));
        assertTrue(validator.validatePayRefundApplyTransition(pendingFinal, rejected));
        assertTrue(validator.validatePayRefundApplyTransition(pendingFirst, cancelled));
        assertTrue(validator.validatePayRefundApplyTransition(pendingFinal, cancelled));
    }

    @Test
    public void testPayRefundApplyIllegalJumpRejected() {
        Integer pendingFirst = PayRefundApplyStatus.PENDING_FIRST.getStatus();
        Integer approved = PayRefundApplyStatus.APPROVED.getStatus();
        Integer recorded = PayRefundApplyStatus.REFUND_RECORDED.getStatus();

        // 待初审直跳审批通过：跳过终审，必须拦截（禁止单人一键通过）
        assertFalse(validator.validatePayRefundApplyTransition(pendingFirst, approved));
        // 待初审直跳已完成：跳过终审与登记，必须拦截
        assertFalse(validator.validatePayRefundApplyTransition(pendingFirst, recorded));
        // 审批通过后不得倒回任一审级
        assertFalse(validator.validatePayRefundApplyTransition(approved, pendingFirst));
        assertFalse(validator.validatePayRefundApplyTransition(approved,
                PayRefundApplyStatus.PENDING_FINAL.getStatus()));
    }

    @Test
    public void testPayRefundApplyTerminalStatesLocked() {
        Integer recorded = PayRefundApplyStatus.REFUND_RECORDED.getStatus();
        Integer rejected = PayRefundApplyStatus.REJECTED.getStatus();
        Integer cancelled = PayRefundApplyStatus.CANCELLED.getStatus();

        // 三个终态不可流出
        assertFalse(validator.validatePayRefundApplyTransition(recorded,
                PayRefundApplyStatus.APPROVED.getStatus()));
        assertFalse(validator.validatePayRefundApplyTransition(rejected,
                PayRefundApplyStatus.PENDING_FIRST.getStatus()));
        assertFalse(validator.validatePayRefundApplyTransition(cancelled,
                PayRefundApplyStatus.PENDING_FINAL.getStatus()));
    }

    @Test
    public void testPayRefundApplyNullAndUnknownRejected() {
        assertFalse(validator.validatePayRefundApplyTransition(null,
                PayRefundApplyStatus.PENDING_FINAL.getStatus()));
        assertFalse(validator.validatePayRefundApplyTransition(
                PayRefundApplyStatus.PENDING_FIRST.getStatus(), null));
        assertFalse(validator.validatePayRefundApplyTransition(999999,
                PayRefundApplyStatus.APPROVED.getStatus()));
    }

    @Test
    public void testGetAllowedNextPayRefundApplyStatuses() {
        Set<Integer> fromPendingFirst = validator.getAllowedNextPayRefundApplyStatuses(
                PayRefundApplyStatus.PENDING_FIRST.getStatus());
        assertEquals(3, fromPendingFirst.size());
        assertTrue(fromPendingFirst.contains(PayRefundApplyStatus.PENDING_FINAL.getStatus()));
        assertTrue(fromPendingFirst.contains(PayRefundApplyStatus.REJECTED.getStatus()));
        assertTrue(fromPendingFirst.contains(PayRefundApplyStatus.CANCELLED.getStatus()));

        Set<Integer> fromApproved = validator.getAllowedNextPayRefundApplyStatuses(
                PayRefundApplyStatus.APPROVED.getStatus());
        assertEquals(1, fromApproved.size());
        assertTrue(fromApproved.contains(PayRefundApplyStatus.REFUND_RECORDED.getStatus()));

        // 终态与未知状态返回空集合而非异常
        assertEquals(0, validator.getAllowedNextPayRefundApplyStatuses(
                PayRefundApplyStatus.REFUND_RECORDED.getStatus()).size());
        assertEquals(0, validator.getAllowedNextPayRefundApplyStatuses(999999).size());
    }
}
