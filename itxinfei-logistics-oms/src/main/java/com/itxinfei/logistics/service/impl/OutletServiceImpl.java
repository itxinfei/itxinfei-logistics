package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.OutletArrivalDTO;
import com.itxinfei.logistics.DTO.OutletExceptionCmd;
import com.itxinfei.logistics.DTO.OutletStatsDTO;
import com.itxinfei.logistics.DTO.PickupLockDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import com.itxinfei.logistics.enums.OrderDeliveryMode;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.OutletExceptionType;
import com.itxinfei.logistics.enums.PickupNoticeStatus;
import com.itxinfei.logistics.enums.exception.ComplaintSlaPolicy;
import com.itxinfei.logistics.enums.exception.ComplaintType;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.event.OrderPickupArrivedEvent;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.mq.EventPublisher;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.IComplaintService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IOutletService;
import com.itxinfei.logistics.service.support.PickupVerifyAttemptGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 自提点异常件与到货/统计服务实现（A-6 /《108》§3.3、§3.4）。
 *
 * <p>边界：只写 oms 自有订单字段；拒收复用 {@link IOrderService#signForDelivery}（现有 12 态），
 * 破损复用 {@link IComplaintService#create}（86 自动建单）。改址目标自提点经 OrgFeign 校验
 * （存在且 {@code org_type=5}）；调度审批环节本期未实现，属已知缺口。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Slf4j
@Service
public class OutletServiceImpl implements IOutletService {

    @Autowired
    private IOrderService orderService;

    @Autowired
    private IComplaintService complaintService;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrgFeign orgFeign;

    @Autowired
    private EventPublisher eventPublisher;

    @Autowired
    private PickupVerifyAttemptGuard pickupVerifyAttemptGuard;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reject(OutletExceptionCmd cmd) {
        Order order = requireOnPickup(cmd);
        // 复用现有拒收流程：允许 8/7→9→11，也兼容已在 9 的自提件
        orderService.signForDelivery(cmd.getOrderId(), false);
        orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .set(Order::getOutletException, OutletExceptionType.REJECTED.getCode())
                .eq(Order::getId, order.getId()));
        log.info("[网点异常] 拒收登记: orderId={}, operatorId={}, reason={}",
                cmd.getOrderId(), cmd.getOperatorId(), cmd.getReason());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void returnTrigger(OutletExceptionCmd cmd) {
        Order order = requireOnPickup(cmd);
        orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .set(Order::getOutletException, OutletExceptionType.RETURN.getCode())
                .set(Order::getPickupNoticeStatus, PickupNoticeStatus.RETURN_TRIGGERED.getCode())
                .eq(Order::getId, order.getId()));
        log.info("[网点异常] 退回触发(手动): orderId={}, operatorId={}", cmd.getOrderId(), cmd.getOperatorId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void redirect(OutletExceptionCmd cmd) {
        Order order = requireOnPickup(cmd);
        String targetPickupOrgId = cmd.getTargetPickupOrgId();
        if (!StringUtils.hasText(targetPickupOrgId)) {
            throw new XfException("改址目标自提点不能为空");
        }
        Long target = IdUtils.parseOrNull(targetPickupOrgId);
        if (target == null) {
            throw new XfException("改址目标自提点ID格式错误");
        }
        if (target.equals(order.getPickupOrgId())) {
            throw new XfException("改址目标与当前自提点相同");
        }
        OrgDTO orgDto = orgFeign.get(target);
        if (orgDto == null || !Integer.valueOf(OrgType.PICKUP_POINT.getType()).equals(orgDto.getOrgType())) {
            throw new XfException("目标自提点不存在或不是自提点类型");
        }
        orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .set(Order::getPickupOrgId, target)
                .set(Order::getOutletException, OutletExceptionType.REDIRECT.getCode())
                // 2026-12-28 拍板：改址后重置为「已通知」并重发到件事件，客户收到新网点与取件码
                .set(Order::getPickupNoticeStatus, PickupNoticeStatus.NOTIFIED.getCode())
                .eq(Order::getId, order.getId()));
        publishPickupArrivedAfterCommit(cmd.getOrderId(), target, LocalDateTime.now());
        log.info("[网点异常] 改址登记: orderId={}, from={}, to={}, operatorId={}",
                cmd.getOrderId(), order.getPickupOrgId(), target, cmd.getOperatorId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String damage(OutletExceptionCmd cmd) {
        Order order = requireOnPickup(cmd);
        String description = cmd.getComplaintDescription();
        if (!StringUtils.hasText(description)) {
            throw new XfException("破损描述不能为空");
        }
        String complaintTitle = StringUtils.hasText(cmd.getComplaintTitle())
                ? cmd.getComplaintTitle().trim() : "自提货物破损-" + order.getOrderNo();
        ComplaintCreateDTO dto = new ComplaintCreateDTO();
        dto.setOrderId(order.getId());
        dto.setType(ComplaintType.DAMAGE.name());
        dto.setTitle(truncate(complaintTitle, 128));
        dto.setDescription(truncate(description.trim(), 1000));
        dto.setAttachments(cmd.getAttachments());
        // 来源 2=配送侧录入（网点员工代客户登记），场景=村级网点（SLA 1 小时）
        dto.setSource(2);
        dto.setComplaintScene(ComplaintSlaPolicy.VILLAGE_OUTLET.name());
        OmsComplaintOrder complaint = complaintService.create(dto, IdUtils.parseOrNull(cmd.getOperatorId()));
        orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .set(Order::getOutletException, OutletExceptionType.DAMAGED.getCode())
                .eq(Order::getId, order.getId()));
        log.info("[网点异常] 破损登记: orderId={}, complaintNo={}, operatorId={}",
                cmd.getOrderId(), complaint.getOrderNo(), cmd.getOperatorId());
        return complaint.getOrderNo();
    }

    @Override
    public IPage<OutletArrivalDTO> customerArrivals(String memberId, List<Integer> statusList,
                                                    Integer page, Integer pageSize) {
        Long mid = IdUtils.parseOrNull(memberId);
        if (mid == null) {
            throw new XfException("会员ID格式错误");
        }
        // 2026-12-31 安全订正：直接按「本人 + 自提点自取」过滤。
        // 原实现先反查会员最近一笔未核销订单的 pickup_org_id，再按网点返回该网点全部到件，
        // 会把同网点其他客户的 receiver_phone 与 pickup_code 明文下发（双因子全部泄露、可冒领），
        // 且订单核销后状态推进到 10 即反查不到、自己的取件记录反而消失。
        Page<Order> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getMemberId, mid)
                .eq(Order::getDeliveryMode, OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode())
                .isNotNull(Order::getPickupArriveTime);
        if (statusList != null && !statusList.isEmpty()) {
            wrapper.in(Order::getStatus, statusList);
        }
        wrapper.orderByDesc(Order::getPickupArriveTime);
        IPage<Order> result = orderMapper.selectPage(iPage, wrapper);

        List<OutletArrivalDTO> items = new ArrayList<>(result.getRecords().size());
        for (Order order : result.getRecords()) {
            items.add(toArrival(order));
        }
        Page<OutletArrivalDTO> out = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        out.setRecords(items);
        return out;
    }

    @Override
    public IPage<OutletArrivalDTO> arrivals(Long pickupOrgId, List<Integer> statusList,
                                            Integer page, Integer pageSize) {
        if (pickupOrgId == null) {
            throw new XfException("网点ID不能为空");
        }
        Page<Order> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getPickupOrgId, pickupOrgId)
                .eq(Order::getDeliveryMode, OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode())
                .isNotNull(Order::getPickupArriveTime);
        if (statusList != null && !statusList.isEmpty()) {
            wrapper.in(Order::getStatus, statusList);
        }
        wrapper.orderByDesc(Order::getPickupArriveTime);
        IPage<Order> result = orderMapper.selectPage(iPage, wrapper);

        List<OutletArrivalDTO> items = new ArrayList<>(result.getRecords().size());
        for (Order order : result.getRecords()) {
            items.add(toArrival(order));
        }
        Page<OutletArrivalDTO> out = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        out.setRecords(items);
        return out;
    }

    @Override
    public OutletStatsDTO stats(Long pickupOrgId, LocalDateTime start, LocalDateTime end) {
        if (pickupOrgId == null) {
            throw new XfException("网点ID不能为空");
        }
        LocalDateTime from = start == null ? LocalDate.now().atStartOfDay() : start;
        LocalDateTime to = end == null ? LocalDate.now().plusDays(1).atStartOfDay() : end;
        Map<String, Object> row = orderMapper.selectOutletStats(pickupOrgId, from, to);

        long arrived = longVal(row, "arrivedCount");
        long verified = longVal(row, "verifiedCount");
        long proxy = longVal(row, "proxyVerifiedCount");
        long overdue7d = longVal(row, "overdue7dCount");
        double avgMinutes = doubleVal(row, "avgPickupMinutes");

        OutletStatsDTO dto = new OutletStatsDTO();
        dto.setOrgId(String.valueOf(pickupOrgId));
        dto.setStartTime(from);
        dto.setEndTime(to);
        dto.setArrivedCount(arrived);
        dto.setVerifiedCount(verified);
        dto.setVerifyRate(ratio(verified, arrived));
        dto.setProxyVerifiedCount(proxy);
        dto.setProxyRatio(ratio(proxy, verified));
        dto.setAvgPickupMinutes(avgMinutes);
        dto.setOverdue7dCount(overdue7d);
        dto.setOverdue7dRatio(ratio(overdue7d, arrived));
        return dto;
    }

    /**
     * 查询自取核销失败锁定状态（Q-V25 人工解封入口，只读）。
     *
     * <p>只读 Redis，不改计数、不动订单；归属校验失败直接抛错，避免管理端拿任意 orgId 探测他网点订单。</p>
     */
    @Override
    public PickupLockDTO queryPickupLock(Long pickupOrgId, String orderId) {
        Order order = requirePickupOrderOfOrg(pickupOrgId, orderId);
        PickupVerifyAttemptGuard.PickupAttemptState state =
                pickupVerifyAttemptGuard.check(order.getId(), order.getMemberId());
        return toLockDto(order, state, state.locked());
    }

    /**
     * 人工解除自取核销失败锁定（Q-V25，2026-12-31 拍板）。
     *
     * <p>清订单 + 会员两个维度：只清订单维度时会员维度仍达阈值，同一会员换单依旧取不出件。
     * 解锁后回查一次状态，仍为锁定则报错（Redis 写入异常时会走到这里），不谎报成功。
     * 冗余清理（本来就没锁）不报错，{@code lockedBefore=false} 供前端提示「本来就没锁」。</p>
     */
    @Override
    public PickupLockDTO unlockPickupLock(Long pickupOrgId, String orderId, String operatorId) {
        Order order = requirePickupOrderOfOrg(pickupOrgId, orderId);
        PickupVerifyAttemptGuard.PickupAttemptState before =
                pickupVerifyAttemptGuard.check(order.getId(), order.getMemberId());
        pickupVerifyAttemptGuard.clear(order.getId(), order.getMemberId());
        PickupVerifyAttemptGuard.PickupAttemptState after =
                pickupVerifyAttemptGuard.check(order.getId(), order.getMemberId());
        if (after.locked()) {
            throw new XfException("解除锁定失败，请稍后重试或等待自动解锁");
        }
        log.warn("[自取核销] 人工解除锁定: orderId={}, orderNo={}, orgId={}, operatorId={}, "
                        + "lockedBefore={}, failCountBefore={}",
                order.getId(), order.getOrderNo(), pickupOrgId, operatorId, before.locked(), before.failCount());
        return toLockDto(order, after, before.locked());
    }

    /**
     * 解封入口的订单归属校验：必须是自提点自取、已入该自提点、且属于路径上的网点。
     *
     * <p>不限制订单状态：已核销订单也可能残留历史计数（理论已被清空），查询与清理都幂等，
     * 卡状态只会让「核销前一刻锁定、随后被网点代取核销」这类真实场景查不到痕迹。</p>
     */
    private Order requirePickupOrderOfOrg(Long pickupOrgId, String orderId) {
        if (pickupOrgId == null) {
            throw new XfException("网点ID不能为空");
        }
        Long oid = IdUtils.parseOrNull(orderId);
        if (oid == null) {
            throw new XfException("订单ID格式错误");
        }
        Order order = orderService.getById(oid);
        if (order == null) {
            throw new XfException("订单不存在");
        }
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(order.getDeliveryMode());
        if (!selfPick || order.getPickupOrgId() == null) {
            throw new XfException("仅自提点自取订单可查看取件锁定");
        }
        if (!pickupOrgId.equals(order.getPickupOrgId())) {
            throw new XfException("订单不属于当前网点，不能操作取件锁定", 403);
        }
        return order;
    }

    private static PickupLockDTO toLockDto(Order order, PickupVerifyAttemptGuard.PickupAttemptState state,
                                           boolean lockedBefore) {
        PickupLockDTO dto = new PickupLockDTO();
        dto.setOrderId(String.valueOf(order.getId()));
        dto.setOrderNo(order.getOrderNo());
        dto.setLocked(state.locked());
        dto.setFailCount(state.failCount());
        // guard 用 Integer.MAX_VALUE 表示「保护已关闭」，别把这个哨兵值透给前端
        dto.setRemainingAttempts(state.remainingAttempts() == Integer.MAX_VALUE ? 0 : state.remainingAttempts());
        dto.setRemainMinutes(state.remainMinutes());
        dto.setLockedBefore(lockedBefore);
        dto.setProtectionEnabled(state.remainingAttempts() != Integer.MAX_VALUE);
        dto.setDegraded(state.degraded());
        return dto;
    }

    /**
     * 自提在库订单校验：仅「自提点订单 + 已入库 + 未核销（8/9）」可登记异常。

     */    private Order requireOnPickup(OutletExceptionCmd cmd) {
        if (cmd == null || cmd.getOperatorOrgId() == null) {
            throw new XfException("操作人所属网点不能为空", 403);
        }
        String orderId = cmd.getOrderId();
        Long oid = IdUtils.parseOrNull(orderId);
        if (oid == null) {
            throw new XfException("订单ID格式错误");
        }
        Order order = orderService.getById(oid);
        if (order == null) {
            throw new XfException("订单不存在");
        }
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(order.getDeliveryMode());
        if (!selfPick || order.getPickupOrgId() == null) {
            throw new XfException("仅自提点订单可登记网点异常");
        }
        if (order.getPickupArriveTime() == null) {
            throw new XfException("包裹尚未入库，不能登记异常");
        }
        if (!cmd.getOperatorOrgId().equals(order.getPickupOrgId())) {
            throw new XfException("订单不属于当前网点，不能登记异常", 403);
        }
        Integer status = order.getStatus();
        if (!OrderStatus.TO_BE_DISPATCHED.getCode().equals(status)
                && !OrderStatus.DISPATCHING.getCode().equals(status)) {
            throw new XfException("订单当前状态[" + status + "]不可登记网点异常", 409);
        }
        return order;
    }

    private static OutletArrivalDTO toArrival(Order order) {
        OutletArrivalDTO dto = new OutletArrivalDTO();
        dto.setOrderId(String.valueOf(order.getId()));
        dto.setOrderNo(order.getOrderNo());
        dto.setStatus(order.getStatus());
        dto.setReceiverName(order.getReceiverName());
        dto.setReceiverPhone(order.getReceiverPhone());
        dto.setPickupCode(order.getPickupCode());
        dto.setPickupOrgId(order.getPickupOrgId() == null ? null : String.valueOf(order.getPickupOrgId()));
        dto.setPickupArriveTime(order.getPickupArriveTime());
        dto.setPickupNoticeStatus(order.getPickupNoticeStatus());
        dto.setOutletException(order.getOutletException());
        dto.setPickupVerifyTime(order.getPickupVerifyTime());
        dto.setPickupVerifyMethod(order.getPickupVerifyMethod());
        return dto;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private static long longVal(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static double doubleVal(Map<String, Object> row, String key) {
        Object value = row == null ? null : row.get(key);
        return value instanceof Number ? ((Number) value).doubleValue() : 0D;
    }

    private static double ratio(long part, long total) {
        return total <= 0 ? 0D : part * 1.0D / total;
    }

    /**
     * 事务提交后发布「到自提点」事件（改址重发，2026-12-28 拍板）：无事务上下文时立即发送。
     *
     * <p>与 {@code OrderServiceImpl#publishPickupArrivedAfterCommit} 同口径：发送失败只记日志，
     * 不回滚改址主流程（通知属旁挂动作）。</p>
     */
    private void publishPickupArrivedAfterCommit(String orderId, Long pickupOrgId, LocalDateTime arriveTime) {
        Runnable publish = () -> {
            try {
                eventPublisher.publishOrderPickupArrived(
                        new OrderPickupArrivedEvent(orderId, pickupOrgId, arriveTime));
            } catch (Exception e) {
                log.error("[改址通知] 事件发布失败（不阻塞改址）: orderId={}, targetOrg={}", orderId, pickupOrgId, e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish.run();
                }
            });
        } else {
            publish.run();
        }
    }
}
