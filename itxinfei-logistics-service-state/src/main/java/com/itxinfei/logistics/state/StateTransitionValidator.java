package com.itxinfei.logistics.state;

import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.OrderStatusTransitions;
import com.itxinfei.logistics.enums.PayRefundApplyStatus;
import com.itxinfei.logistics.enums.PayReconcileBatchStatus;
import com.itxinfei.logistics.enums.exception.ComplaintStatus;
import com.itxinfei.logistics.enums.exception.ExceptionClaimStatus;
import com.itxinfei.logistics.enums.finance.FreightApprovalStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStopStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 状态流转校验器（全项目唯一状态机真源）
 *
 * 替代 Spring Statemachine，实现轻量级状态管理。
 * 优势：无额外依赖、性能好、易维护。
 *
 * <p><b>模块归属</b>：本模块由 itxinfei-logistics-work 下沉而来（2026-12-13，EXC-01 需要订单域复用），
 * 单独成 {@code itxinfei-logistics-service-state}——因为校验图同时消费 oms-domain 与 work-domain 的状态枚举，
 * 放在 common 或任一 domain 都会形成循环依赖。oms / work 均依赖本模块，禁止在任何业务模块另写状态判断。</p>
 *
 * 校验规则：
 * 1. 订单状态流转 —— 规则单源化至共享类 {@link OrderStatusTransitions}（itxinfei-logistics-oms 同源），本类仅负责校验与日志
 * 2. 运单状态流转（status / schedulingStatus 双维度）
 * 3. 运输任务状态流转
 * 4. 取派件任务 / 配载方案 / 异常理赔（EXC_CLAIM）流转
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-07-01
 */
@Slf4j
@Component
public class StateTransitionValidator {

    /**
     * 运单-状态 流转图（维度一：status 字段）
     * 注意：运单同时存在 status 与 schedulingStatus 两个独立维度，
     * 二者 code 取值重叠（如 CREATED=1 与 TO_BE_SCHEDULED=1），
     * 因此必须拆分为两张独立流转图，禁止共用同一 Map 的 code 作为 key。
     */
    private static final Map<Integer, Set<Integer>> TRANSPORT_ORDER_STATUS_TRANSITIONS = new HashMap<>();

    /**
     * 运单-调度状态 流转图（维度二：schedulingStatus 字段）
     */
    private static final Map<Integer, Set<Integer>> TRANSPORT_ORDER_SCHEDULING_TRANSITIONS = new HashMap<>();

    /**
     * 运输任务状态流转图
     */
    private static final Map<Integer, Set<Integer>> TRANSPORT_TASK_TRANSITIONS = new HashMap<>();

    /**
     * 取派件任务状态流转图（D7：此前该域无校验，CANCELLED 可被 handover 置回 CONFIRM）
     *
     * <p>实际代码路径（盘点全部 setStatus 调用点）：
     * 揽收 PENDING→CONFIRM；交件 CONFIRM→COMPLETED；接件 PENDING→CONFIRM；
     * 妥投 CONFIRM→COMPLETED；管理端/客户端取消 →CANCELLED。
     * PENDING 直通 COMPLETED 一并放行（补单/数据修复场景），终态不可再流出。</p>
     */
    private static final Map<Integer, Set<Integer>> PICKUP_DISPATCH_TASK_TRANSITIONS = new HashMap<>();

    /**
     * 配载方案状态流转图（C8《77》§6.3）
     *
     * <p>DRAFT(1)→CONFIRMED(2)/CANCELLED(6)；CONFIRMED(2)→LOADING(3)/CANCELLED(6)；
     * LOADING(3)→SEALED(4)/CANCELLED(6)；SEALED(4)→LOADING(3，发车前解封需权限)/DEPARTED(7)；
     * DEPARTED(7)→UNLOADED(5)；UNLOADED(5)/CANCELLED(6) 为终态。</p>
     */
    private static final Map<Integer, Set<Integer>> LOAD_PLAN_TRANSITIONS = new HashMap<>();

    /**
     * 异常理赔状态流转图（EXC-01 卡 B，《07》§11.8）
     *
     * <p>REGISTERED(1) → RESPONSIBILITY_CONFIRMED(2) / CANCELLED(4)；
     * RESPONSIBILITY_CONFIRMED(2) → COMPENSATED(3)；
     * COMPENSATED(3) / CANCELLED(4) 为终态。倒退/跳变一律拒绝。</p>
     */
    private static final Map<Integer, Set<Integer>> EXCEPTION_CLAIM_TRANSITIONS = new HashMap<>();

    /**
     * 客服工单状态流转图（C19，《86》§7.3 6 态重做）
     *
     * <p>SUBMITTED(1) → ACCEPTED(2) / REJECTED(6)；ACCEPTED(2) → FAULT_CONFIRMED(3) / REJECTED(6)；
     * FAULT_CONFIRMED(3) → COMPENSATED(4) / CLOSED(5)；COMPENSATED(4) → CLOSED(5)；
     * CLOSED(5) / REJECTED(6) 为终态。倒退/跳变一律拒绝。</p>
     */
    private static final Map<Integer, Set<Integer>> COMPLAINT_TRANSITIONS = new HashMap<>();

    /**
     * 运费审批单状态流转图（《79》卡 H-4，POD-08 FR-104）
     *
     * <p>SUBMITTED(0) → APPROVED(1) / REJECTED(2) / WITHDRAWN(3)；
     * 1/2/3 为终态（通过后是否打款不在本状态机，D-27：审批通过≠打款）。</p>
     */
    private static final Map<Integer, Set<Integer>> FREIGHT_APPROVAL_TRANSITIONS = new HashMap<>();

    /**
     * 退款申请单状态流转图（PAY-03 两级审批登记态，《137》§四）
     *
     * <p>PENDING_FIRST(1) → PENDING_FINAL(2) / REJECTED(4) / CANCELLED(5)；
     * PENDING_FINAL(2) → APPROVED(3) / REJECTED(4) / CANCELLED(5)；
     * APPROVED(3) → REFUND_RECORDED(6)；4/5/6 为终态。倒退/跳变一律拒绝。</p>
     */
    private static final Map<Integer, Set<Integer>> PAY_REFUND_APPLY_TRANSITIONS = new HashMap<>();

    /**
     * 渠道对账批次状态流转图（PAY-04，《138》§三）
     *
     * <p>PENDING(0) → CONFIRMED(1)；1 为终态。只描述「文件已导入、差异已人工核对登记」，
     * 不代表资金到账或已原路退回（D-65 + Q-X46）。</p>
     */
    private static final Map<Integer, Set<Integer>> PAY_RECONCILE_BATCH_TRANSITIONS = new HashMap<>();

    /**
     * 配载方案停靠点状态流转图（FTL-01 整车多点装卸，《55》§6.23）
     *
     * <p>PENDING(0) → ARRIVED(1) / SKIPPED(3)；
     * ARRIVED(1) → DONE(2) / SKIPPED(3)；
     * DONE(2) / SKIPPED(3) 为终态。倒退/跳变一律拒绝。</p>
     *
     * <p>口径：《55》§6.23 规则③「状态机扩展需走 StateTransitionValidator（禁止新建状态机）」，
     * 故停靠点状态不另立校验逻辑，统一登记在本类。</p>
     */
    private static final Map<Integer, Set<Integer>> LOAD_PLAN_STOP_TRANSITIONS = new HashMap<>();

    /**
     * 初始化配载方案停靠点状态流转规则（FTL-01）
     */
    private static void initLoadPlanStopTransitions() {
        // 待执行 → 已到达 / 已跳过
        LOAD_PLAN_STOP_TRANSITIONS.put(LoadPlanStopStatus.PENDING.getCode(), new HashSet<>(Arrays.asList(
            LoadPlanStopStatus.ARRIVED.getCode(),
            LoadPlanStopStatus.SKIPPED.getCode()
        )));

        // 已到达 → 已完成 / 已跳过
        LOAD_PLAN_STOP_TRANSITIONS.put(LoadPlanStopStatus.ARRIVED.getCode(), new HashSet<>(Arrays.asList(
            LoadPlanStopStatus.DONE.getCode(),
            LoadPlanStopStatus.SKIPPED.getCode()
        )));
    }

    static {
        // 初始化运单状态流转规则（状态维度与调度状态维度分离，避免 code 冲突）
        initTransportOrderStatusTransitions();
        initTransportOrderSchedulingStatusTransitions();

        // 初始化运输任务状态流转规则
        initTransportTaskTransitions();

        // 初始化取派件任务状态流转规则（D7）
        initPickupDispatchTaskTransitions();

        // 初始化配载方案状态流转规则（C8《77》）
        initLoadPlanTransitions();

        // 初始化异常理赔状态流转规则（EXC-01 卡 B）
        initExceptionClaimTransitions();

        // 初始化客服工单状态流转规则（C19）
        initComplaintTransitions();

        // 初始化运费审批单状态流转规则（卡 H-4）
        initFreightApprovalTransitions();

        // 初始化退款申请单状态流转规则（PAY-03，《137》）
        initPayRefundApplyTransitions();
        initPayReconcileBatchTransitions();

        // 初始化配载方案停靠点状态流转规则（FTL-01 整车多点装卸）
        initLoadPlanStopTransitions();

        // 全部流转图对外只读：防止调用方拿到内部可变 Set 后改坏唯一的状态机真源（R-state-002）
        TRANSPORT_ORDER_STATUS_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        TRANSPORT_ORDER_SCHEDULING_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        TRANSPORT_TASK_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        PICKUP_DISPATCH_TASK_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        LOAD_PLAN_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        EXCEPTION_CLAIM_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        COMPLAINT_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        FREIGHT_APPROVAL_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        PAY_REFUND_APPLY_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        PAY_RECONCILE_BATCH_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
        LOAD_PLAN_STOP_TRANSITIONS.replaceAll((k, v) -> Collections.unmodifiableSet(v));
    }

    /**
     * 初始化运单-状态(status)维度流转规则
     *
     * 运单 status 同时承载两种业务子流程（共用同一字段，无法区分）：
     *   - 司机干线/支线：新建(1) → 已装车(2) → 到达(3)/到达终端网点(4) → 已签收(5)/拒收(6)
     *   - 快递员末端派送：新建(1) → 已签收(5)/拒收(6)
     * 因此流转图取两条实际代码路径的并集，仅拦截明显非法的回退/跳跃。
     *
     * 新建(1) → 已装车(2) / 已签收(5) / 拒收(6)
     * 已装车(2) → 到达(3) / 到达终端网点(4)
     * 到达(3) → 到达终端网点(4)
     * 到达终端网点(4) → 已签收(5) / 拒收(6)
     */
    private static void initTransportOrderStatusTransitions() {
        // 新建 → 已装车 / 已签收 / 拒收（司机装车 或 快递员末端直签）
        TRANSPORT_ORDER_STATUS_TRANSITIONS.put(TransportOrderStatus.CREATED.getCode(), new HashSet<>(Arrays.asList(
            TransportOrderStatus.LOADED.getCode(),
            TransportOrderStatus.RECEIVED.getCode(),
            TransportOrderStatus.REJECTED.getCode()
        )));

        // 已装车 → 到达 / 到达终端网点（是否终点网点决定跳到 ARRIVED 还是 ARRIVED_END）
        TRANSPORT_ORDER_STATUS_TRANSITIONS.put(TransportOrderStatus.LOADED.getCode(), new HashSet<>(Arrays.asList(
            TransportOrderStatus.ARRIVED.getCode(),
            TransportOrderStatus.ARRIVED_END.getCode()
        )));

        // 到达 → 到达终端网点
        TRANSPORT_ORDER_STATUS_TRANSITIONS.put(TransportOrderStatus.ARRIVED.getCode(), new HashSet<>(Collections.singletonList(
            TransportOrderStatus.ARRIVED_END.getCode()
        )));

        // 到达终端网点 → 已签收 / 拒收
        TRANSPORT_ORDER_STATUS_TRANSITIONS.put(TransportOrderStatus.ARRIVED_END.getCode(), new HashSet<>(Arrays.asList(
            TransportOrderStatus.RECEIVED.getCode(),
            TransportOrderStatus.REJECTED.getCode()
        )));

        // 已签收、拒收 → 终态
        TRANSPORT_ORDER_STATUS_TRANSITIONS.put(TransportOrderStatus.RECEIVED.getCode(), Collections.emptySet());
        TRANSPORT_ORDER_STATUS_TRANSITIONS.put(TransportOrderStatus.REJECTED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化运单-调度状态(schedulingStatus)维度流转规则
     *
     * 待调度(1) → 已调度(3)
     * 未匹配到线路(2) → 已调度(3)（允许重新调度）
     * 已调度(3) → 终态
     */
    private static void initTransportOrderSchedulingStatusTransitions() {
        // 待调度 → 已调度
        TRANSPORT_ORDER_SCHEDULING_TRANSITIONS.put(TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode(), new HashSet<>(Collections.singletonList(
            TransportOrderSchedulingStatus.SCHEDULED.getCode()
        )));

        // 未匹配到线路 → 已调度（允许人工/自动重新调度）
        TRANSPORT_ORDER_SCHEDULING_TRANSITIONS.put(TransportOrderSchedulingStatus.NO_MATCH_TRANSPORTLINE.getCode(), new HashSet<>(Collections.singletonList(
            TransportOrderSchedulingStatus.SCHEDULED.getCode()
        )));

        // 已调度 → 终态
        TRANSPORT_ORDER_SCHEDULING_TRANSITIONS.put(TransportOrderSchedulingStatus.SCHEDULED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化运输任务状态流转规则
     *
     * 待执行(1) → 进行中(2)
     * 进行中(2) → 待确认(3)
     * 待确认(3) → 已完成(4) / 已取消(5)
     */
    private static void initTransportTaskTransitions() {
        // 待执行 → 进行中
        TRANSPORT_TASK_TRANSITIONS.put(TransportTaskStatus.PENDING.getCode(), new HashSet<>(Collections.singletonList(
            TransportTaskStatus.PROCESSING.getCode()
        )));

        // 进行中 → 待确认
        TRANSPORT_TASK_TRANSITIONS.put(TransportTaskStatus.PROCESSING.getCode(), new HashSet<>(Collections.singletonList(
            TransportTaskStatus.CONFIRM.getCode()
        )));

        // 待确认 → 已完成 / 已取消
        TRANSPORT_TASK_TRANSITIONS.put(TransportTaskStatus.CONFIRM.getCode(), new HashSet<>(Arrays.asList(
            TransportTaskStatus.COMPLETED.getCode(),
            TransportTaskStatus.CANCELLED.getCode()
        )));

        // 已完成、已取消 → 终态
        TRANSPORT_TASK_TRANSITIONS.put(TransportTaskStatus.COMPLETED.getCode(), Collections.emptySet());
        TRANSPORT_TASK_TRANSITIONS.put(TransportTaskStatus.CANCELLED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化取派件任务状态流转规则（D7）
     *
     * 待执行(1) → 进行中(2) / 待确认(3) / 已完成(4) / 已取消(5)
     * 进行中(2) → 待确认(3) / 已完成(4) / 已取消(5)
     * 待确认(3) → 已完成(4) / 已取消(5)
     * 已完成(4) / 已取消(5) → 终态（不可倒退，尤防 CANCELLED 被接件/妥投重新激活）
     */
    private static void initPickupDispatchTaskTransitions() {
        // 待执行 → 进行中 / 待确认 / 已完成 / 已取消
        PICKUP_DISPATCH_TASK_TRANSITIONS.put(PickupDispatchTaskStatus.PENDING.getCode(), new HashSet<>(Arrays.asList(
            PickupDispatchTaskStatus.PROCESSING.getCode(),
            PickupDispatchTaskStatus.CONFIRM.getCode(),
            PickupDispatchTaskStatus.COMPLETED.getCode(),
            PickupDispatchTaskStatus.CANCELLED.getCode()
        )));

        // 进行中 → 待确认 / 已完成 / 已取消
        PICKUP_DISPATCH_TASK_TRANSITIONS.put(PickupDispatchTaskStatus.PROCESSING.getCode(), new HashSet<>(Arrays.asList(
            PickupDispatchTaskStatus.CONFIRM.getCode(),
            PickupDispatchTaskStatus.COMPLETED.getCode(),
            PickupDispatchTaskStatus.CANCELLED.getCode()
        )));

        // 待确认 → 已完成 / 已取消
        PICKUP_DISPATCH_TASK_TRANSITIONS.put(PickupDispatchTaskStatus.CONFIRM.getCode(), new HashSet<>(Arrays.asList(
            PickupDispatchTaskStatus.COMPLETED.getCode(),
            PickupDispatchTaskStatus.CANCELLED.getCode()
        )));

        // 已完成、已取消 → 终态
        PICKUP_DISPATCH_TASK_TRANSITIONS.put(PickupDispatchTaskStatus.COMPLETED.getCode(), Collections.emptySet());
        PICKUP_DISPATCH_TASK_TRANSITIONS.put(PickupDispatchTaskStatus.CANCELLED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化配载方案状态流转规则（C8《77》§6.3）
     */
    private static void initLoadPlanTransitions() {
        // 待人工 → 已确认 / 已取消
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.DRAFT.getCode(), new HashSet<>(Arrays.asList(
                LoadPlanStatus.CONFIRMED.getCode(),
                LoadPlanStatus.CANCELLED.getCode()
        )));

        // 已确认 → 装车中 / 已取消
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.CONFIRMED.getCode(), new HashSet<>(Arrays.asList(
                LoadPlanStatus.LOADING.getCode(),
                // 已确认方案在全部运单装车完成（seal 内校验 STATUS_DONE）后允许直接封签，
                // 否则 seal 的前置校验与状态机双口径不一致（2026-12-12 收口）
                LoadPlanStatus.SEALED.getCode(),
                LoadPlanStatus.CANCELLED.getCode()
        )));

        // 装车中 → 已封签 / 已取消
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.LOADING.getCode(), new HashSet<>(Arrays.asList(
                LoadPlanStatus.SEALED.getCode(),
                LoadPlanStatus.CANCELLED.getCode()
        )));

        // 已封签 → 装车中（发车前解封）/ 已发车
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.SEALED.getCode(), new HashSet<>(Arrays.asList(
                LoadPlanStatus.LOADING.getCode(),
                LoadPlanStatus.DEPARTED.getCode()
        )));

        // 已发车 → 已卸车（到车核验完成）；发车后不可回退解封
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.DEPARTED.getCode(), new HashSet<>(Collections.singletonList(
                LoadPlanStatus.UNLOADED.getCode()
        )));

        // 已卸车、已取消 → 终态
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.UNLOADED.getCode(), Collections.emptySet());
        LOAD_PLAN_TRANSITIONS.put(LoadPlanStatus.CANCELLED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化异常理赔状态流转规则（EXC-01 卡 B）
     */
    private static void initExceptionClaimTransitions() {
        // 登记 → 已定责 / 已取消
        EXCEPTION_CLAIM_TRANSITIONS.put(ExceptionClaimStatus.REGISTERED.getCode(), new HashSet<>(Arrays.asList(
                ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode(),
                ExceptionClaimStatus.CANCELLED.getCode()
        )));

        // 已定责 → 已赔付
        EXCEPTION_CLAIM_TRANSITIONS.put(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode(), new HashSet<>(Collections.singletonList(
                ExceptionClaimStatus.COMPENSATED.getCode()
        )));

        // 已赔付、已取消 → 终态（倒退/跳变禁写）
        EXCEPTION_CLAIM_TRANSITIONS.put(ExceptionClaimStatus.COMPENSATED.getCode(), Collections.emptySet());
        EXCEPTION_CLAIM_TRANSITIONS.put(ExceptionClaimStatus.CANCELLED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化客服工单状态流转规则（C19）
     */
    private static void initComplaintTransitions() {
        // 已提交 → 已受理 / 已驳回
        COMPLAINT_TRANSITIONS.put(ComplaintStatus.SUBMITTED.getCode(), new HashSet<>(Arrays.asList(
                ComplaintStatus.ACCEPTED.getCode(),
                ComplaintStatus.REJECTED.getCode()
        )));

        // 已受理 → 已定责 / 已驳回
        COMPLAINT_TRANSITIONS.put(ComplaintStatus.ACCEPTED.getCode(), new HashSet<>(Arrays.asList(
                ComplaintStatus.FAULT_CONFIRMED.getCode(),
                ComplaintStatus.REJECTED.getCode()
        )));

        // 已定责 → 已赔付 / 已关闭（未涉及赔付可直接关闭）
        COMPLAINT_TRANSITIONS.put(ComplaintStatus.FAULT_CONFIRMED.getCode(), new HashSet<>(Arrays.asList(
                ComplaintStatus.COMPENSATED.getCode(),
                ComplaintStatus.CLOSED.getCode()
        )));

        // 已赔付 → 已关闭（KPI 归因触发点）
        COMPLAINT_TRANSITIONS.put(ComplaintStatus.COMPENSATED.getCode(), Collections.singleton(
                ComplaintStatus.CLOSED.getCode()
        ));

        // 已关闭、已驳回 → 终态（倒退/跳变禁写）
        COMPLAINT_TRANSITIONS.put(ComplaintStatus.CLOSED.getCode(), Collections.emptySet());
        COMPLAINT_TRANSITIONS.put(ComplaintStatus.REJECTED.getCode(), Collections.emptySet());
    }

    /**
     * 初始化运费审批单状态流转规则（《79》卡 H-4）
     */
    private static void initFreightApprovalTransitions() {
        // 待审批 → 已通过 / 已驳回 / 已撤回
        FREIGHT_APPROVAL_TRANSITIONS.put(FreightApprovalStatus.SUBMITTED.getCode(), new HashSet<>(Arrays.asList(
                FreightApprovalStatus.APPROVED.getCode(),
                FreightApprovalStatus.REJECTED.getCode(),
                FreightApprovalStatus.WITHDRAWN.getCode()
        )));

        // 三个终态：禁止回退（要重批就新开一单，历史才完整）
        FREIGHT_APPROVAL_TRANSITIONS.put(FreightApprovalStatus.APPROVED.getCode(), Collections.emptySet());
        FREIGHT_APPROVAL_TRANSITIONS.put(FreightApprovalStatus.REJECTED.getCode(), Collections.emptySet());
        FREIGHT_APPROVAL_TRANSITIONS.put(FreightApprovalStatus.WITHDRAWN.getCode(), Collections.emptySet());
    }

    /**
     * 初始化退款申请单状态流转规则（PAY-03，《137》§四）
     */
    private static void initPayRefundApplyTransitions() {
        // 待初审 → 待终审 / 已驳回 / 已作废
        PAY_REFUND_APPLY_TRANSITIONS.put(PayRefundApplyStatus.PENDING_FIRST.getStatus(), new HashSet<>(Arrays.asList(
                PayRefundApplyStatus.PENDING_FINAL.getStatus(),
                PayRefundApplyStatus.REJECTED.getStatus(),
                PayRefundApplyStatus.CANCELLED.getStatus()
        )));

        // 待终审 → 审批通过 / 已驳回 / 已作废
        PAY_REFUND_APPLY_TRANSITIONS.put(PayRefundApplyStatus.PENDING_FINAL.getStatus(), new HashSet<>(Arrays.asList(
                PayRefundApplyStatus.APPROVED.getStatus(),
                PayRefundApplyStatus.REJECTED.getStatus(),
                PayRefundApplyStatus.CANCELLED.getStatus()
        )));

        // 审批通过 → 已完成（登记线下退款）
        PAY_REFUND_APPLY_TRANSITIONS.put(PayRefundApplyStatus.APPROVED.getStatus(), new HashSet<>(Collections.singletonList(
                PayRefundApplyStatus.REFUND_RECORDED.getStatus()
        )));

        // 已驳回、已作废、已完成 → 终态（禁止回退，需要重开就新发起一单）
        PAY_REFUND_APPLY_TRANSITIONS.put(PayRefundApplyStatus.REJECTED.getStatus(), Collections.emptySet());
        PAY_REFUND_APPLY_TRANSITIONS.put(PayRefundApplyStatus.CANCELLED.getStatus(), Collections.emptySet());
        PAY_REFUND_APPLY_TRANSITIONS.put(PayRefundApplyStatus.REFUND_RECORDED.getStatus(), Collections.emptySet());
    }

    /**
     * 初始化渠道对账批次状态流转规则（PAY-04，《138》§三）
     */
    private static void initPayReconcileBatchTransitions() {
        // 待核对 → 已核对（差异逐笔标注处理结论后整批确认）
        PAY_RECONCILE_BATCH_TRANSITIONS.put(PayReconcileBatchStatus.PENDING.getStatus(),
                new HashSet<>(Collections.singletonList(PayReconcileBatchStatus.CONFIRMED.getStatus())));

        // 已核对 → 终态（锁定，反锁须新导入批次留痕）
        PAY_RECONCILE_BATCH_TRANSITIONS.put(PayReconcileBatchStatus.CONFIRMED.getStatus(), Collections.emptySet());
    }

    /**
     * 校验订单状态流转是否合法
     *
     * @param currentStatus 当前状态
     * @param targetStatus 目标状态
     * @return 是否允许流转
     */
    public boolean validateOrderStatusTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("订单状态校验失败：状态值不能为空");
            return false;
        }

        if (!OrderStatusTransitions.canTransition(currentStatus, targetStatus)) {
            // 当前状态不在流转图中（未知状态码）与普通非法流转分别记录，便于定位
            if (OrderStatus.lookup(currentStatus) == null) {
                log.warn("订单状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
                return false;
            }
            log.warn("订单状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                OrderStatus.lookup(currentStatus),
                OrderStatus.lookup(targetStatus));
            return false;
        }

        return true;
    }

    /**
     * 校验运单-状态(status)维度流转是否合法
     *
     * @param currentStatus 当前状态（TransportOrderStatus.code）
     * @param targetStatus 目标状态（TransportOrderStatus.code）
     * @return 是否允许流转
     */
    public boolean validateTransportOrderStatusTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("运单状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = TRANSPORT_ORDER_STATUS_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("运单状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("运单状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                TransportOrderStatus.lookup(currentStatus),
                TransportOrderStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 校验运单-调度状态(schedulingStatus)维度流转是否合法
     *
     * @param currentSchedulingStatus 当前调度状态（TransportOrderSchedulingStatus.code）
     * @param targetSchedulingStatus 目标调度状态（TransportOrderSchedulingStatus.code）
     * @return 是否允许流转
     */
    public boolean validateTransportOrderSchedulingTransition(Integer currentSchedulingStatus, Integer targetSchedulingStatus) {
        if (currentSchedulingStatus == null || targetSchedulingStatus == null) {
            log.warn("运单调度状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = TRANSPORT_ORDER_SCHEDULING_TRANSITIONS.get(currentSchedulingStatus);
        if (allowedTransitions == null) {
            log.warn("运单调度状态校验失败：当前状态[{}]不存在或为终态", currentSchedulingStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetSchedulingStatus);
        if (!allowed) {
            log.warn("运单调度状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                TransportOrderSchedulingStatus.lookup(currentSchedulingStatus),
                TransportOrderSchedulingStatus.lookup(targetSchedulingStatus));
        }

        return allowed;
    }

    /**
     * 校验运输任务状态流转是否合法
     *
     * @param currentStatus 当前状态
     * @param targetStatus 目标状态
     * @return 是否允许流转
     */
    public boolean validateTransportTaskTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("运输任务状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = TRANSPORT_TASK_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("运输任务状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("运输任务状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                TransportTaskStatus.lookup(currentStatus),
                TransportTaskStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 校验取派件任务状态流转是否合法（D7）
     *
     * @param currentStatus 当前状态（PickupDispatchTaskStatus.code）
     * @param targetStatus 目标状态（PickupDispatchTaskStatus.code）
     * @return 是否允许流转
     */
    public boolean validatePickupDispatchTaskTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("取派件任务状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = PICKUP_DISPATCH_TASK_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("取派件任务状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("取派件任务状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                PickupDispatchTaskStatus.lookup(currentStatus),
                PickupDispatchTaskStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 校验异常理赔状态流转是否合法（EXC-01 卡 B）
     *
     * @param currentStatus 当前状态（ExceptionClaimStatus.code）
     * @param targetStatus  目标状态（ExceptionClaimStatus.code）
     * @return 是否允许流转
     */
    public boolean validateExceptionClaimTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("异常理赔状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = EXCEPTION_CLAIM_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("异常理赔状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("异常理赔状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    ExceptionClaimStatus.lookup(currentStatus),
                    ExceptionClaimStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 校验客服工单状态流转是否合法（C19）
     *
     * @param currentStatus 当前状态（ComplaintStatus.code）
     * @param targetStatus  目标状态（ComplaintStatus.code）
     * @return 是否允许流转
     */
    public boolean validateComplaintTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("客服工单状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = COMPLAINT_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("客服工单状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("客服工单状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    ComplaintStatus.lookup(currentStatus),
                    ComplaintStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 校验运费审批单状态流转是否合法（《79》卡 H-4）
     *
     * @param currentStatus 当前状态（FreightApprovalStatus.code）
     * @param targetStatus  目标状态（FreightApprovalStatus.code）
     * @return 是否允许流转
     */
    public boolean validateFreightApprovalTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("运费审批单状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = FREIGHT_APPROVAL_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("运费审批单状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("运费审批单状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    FreightApprovalStatus.lookup(currentStatus),
                    FreightApprovalStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 获取订单允许的下一个状态
     *
     * <p>说明：以下 {@code getAllowedNextXxx} 一族方法并非死代码——
     * 管理端「可流转状态」下拉、以及本模块单测都直接依赖它们取下一状态集合，
     * 返回值已统一不可变（见 static 块），禁止删除或改为可变集合。</p>
     *
     * @param currentStatus 当前状态
     * @return 允许的下一个状态集合（不可变）
     */
    public Set<Integer> getAllowedNextOrderStatuses(Integer currentStatus) {
        return OrderStatusTransitions.allowedNextStatuses(currentStatus);
    }

    /**
     * 获取运单-状态(status)维度允许的下一个状态
     *
     * @param currentStatus 当前状态（TransportOrderStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextTransportOrderStatuses(Integer currentStatus) {
        return TRANSPORT_ORDER_STATUS_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 获取运单-调度状态(schedulingStatus)维度允许的下一个状态
     *
     * @param currentSchedulingStatus 当前调度状态（TransportOrderSchedulingStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextTransportOrderSchedulingStatuses(Integer currentSchedulingStatus) {
        return TRANSPORT_ORDER_SCHEDULING_TRANSITIONS.getOrDefault(currentSchedulingStatus, Collections.emptySet());
    }

    /**
     * 获取运输任务允许的下一个状态
     *
     * @param currentStatus 当前状态
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextTransportTaskStatuses(Integer currentStatus) {
        return TRANSPORT_TASK_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 获取取派件任务允许的下一个状态（D7）
     *
     * @param currentStatus 当前状态（PickupDispatchTaskStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextPickupDispatchTaskStatuses(Integer currentStatus) {
        return PICKUP_DISPATCH_TASK_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 校验配载方案状态流转是否合法（C8《77》§6.3）
     *
     * @param currentStatus 当前状态（LoadPlanStatus.code）
     * @param targetStatus  目标状态（LoadPlanStatus.code）
     * @return 是否允许流转
     */
    public boolean validateLoadPlanTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("配载方案状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = LOAD_PLAN_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("配载方案状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("配载方案状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    LoadPlanStatus.lookup(currentStatus),
                    LoadPlanStatus.lookup(targetStatus));
        }

        return allowed;
    }

    /**
     * 获取配载方案允许的下一个状态（C8《77》§6.3）
     *
     * @param currentStatus 当前状态（LoadPlanStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextLoadPlanStatuses(Integer currentStatus) {
        return LOAD_PLAN_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 校验配载方案停靠点状态流转是否合法（FTL-01 整车多点装卸，《55》§6.23 规则③）
     *
     * @param currentStatus 当前状态（LoadPlanStopStatus.code）
     * @param targetStatus  目标状态（LoadPlanStopStatus.code）
     * @return 是否允许流转
     */
    public boolean validateLoadPlanStopTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("停靠点状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = LOAD_PLAN_STOP_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("停靠点状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("停靠点状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    LoadPlanStopStatus.label(currentStatus),
                    LoadPlanStopStatus.label(targetStatus));
        }

        return allowed;
    }

    /**
     * 获取配载方案停靠点允许的下一个状态（FTL-01）
     *
     * @param currentStatus 当前状态（LoadPlanStopStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextLoadPlanStopStatuses(Integer currentStatus) {
        return LOAD_PLAN_STOP_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 获取异常理赔允许的下一个状态（EXC-01 卡 B）
     *
     * @param currentStatus 当前状态（ExceptionClaimStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextExceptionClaimStatuses(Integer currentStatus) {
        return EXCEPTION_CLAIM_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 获取客服工单允许的下一个状态（C19）
     *
     * @param currentStatus 当前状态（ComplaintStatus.code）
     * @return 允许的下一个状态集合
     */
    public Set<Integer> getAllowedNextComplaintStatuses(Integer currentStatus) {
        return COMPLAINT_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 校验退款申请单状态流转是否合法（PAY-03，《137》§四）
     *
     * @param currentStatus 当前状态（PayRefundApplyStatus.status）
     * @param targetStatus  目标状态（PayRefundApplyStatus.status）
     * @return 是否允许流转
     */
    public boolean validatePayRefundApplyTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("退款申请单状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = PAY_REFUND_APPLY_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("退款申请单状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("退款申请单状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    PayRefundApplyStatus.getEnumByStatus(currentStatus),
                    PayRefundApplyStatus.getEnumByStatus(targetStatus));
        }

        return allowed;
    }

    /**
     * 获取退款申请单允许的下一个状态（不可变集合）
     *
     * @param currentStatus 当前状态
     * @return 允许的下一个状态集合（不可变）
     */
    public Set<Integer> getAllowedNextPayRefundApplyStatuses(Integer currentStatus) {
        return PAY_REFUND_APPLY_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }

    /**
     * 校验渠道对账批次状态流转是否合法（PAY-04，《138》§三）
     *
     * @param currentStatus 当前状态（PayReconcileBatchStatus.status）
     * @param targetStatus  目标状态（PayReconcileBatchStatus.status）
     * @return 是否允许流转
     */
    public boolean validatePayReconcileBatchTransition(Integer currentStatus, Integer targetStatus) {
        if (currentStatus == null || targetStatus == null) {
            log.warn("对账批次状态校验失败：状态值不能为空");
            return false;
        }

        Set<Integer> allowedTransitions = PAY_RECONCILE_BATCH_TRANSITIONS.get(currentStatus);
        if (allowedTransitions == null) {
            log.warn("对账批次状态校验失败：当前状态[{}]不存在或为终态", currentStatus);
            return false;
        }

        boolean allowed = allowedTransitions.contains(targetStatus);
        if (!allowed) {
            log.warn("对账批次状态流转非法：当前状态[{}]不能流转到目标状态[{}]",
                    PayReconcileBatchStatus.getEnumByStatus(currentStatus),
                    PayReconcileBatchStatus.getEnumByStatus(targetStatus));
        }

        return allowed;
    }

    /**
     * 获取渠道对账批次允许的下一个状态（不可变集合）
     *
     * @param currentStatus 当前状态
     * @return 允许的下一个状态集合（不可变）
     */
    public Set<Integer> getAllowedNextPayReconcileBatchStatuses(Integer currentStatus) {
        return PAY_RECONCILE_BATCH_TRANSITIONS.getOrDefault(currentStatus, Collections.emptySet());
    }
}
