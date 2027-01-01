package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.mapper.TaskPickupDispatchMapper;
import com.itxinfei.logistics.service.IAutoDispatchFallbackService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 取派件任务自动派兜底实现（D-43）。
 *
 * <p>触发口径：{@code assigned_status ∈ {待分配(1), 待人工分配(3)}} 且 {@code create_time} 早于
 * 「当前时间 − 超时分钟数」的任务；每轮限量处理，条件写（CAS）防并发重复派。</p>
 *
 * <p>选人口径：先按任务所属网点（{@code org_id}）经 {@link UserFeign#list} 取该网点
 * 岗位＝快递员（{@link StaticStation#COURIER_ID}）且启用的候选，再按各快递员名下
 * 「状态 ∈ {待执行, 进行中, 待确认}」的任务数升序取负载最低者；并列取 id 小者保证结果稳定。
 * 网下无候选人时把任务置为「待人工分配(3)」，不硬派。</p>
 *
 * <p>不做的事（本期范围外）：抢单池与抢单端点、跨网点/跨区域派、距离排序、消息通知。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
public class AutoDispatchFallbackServiceImpl implements IAutoDispatchFallbackService {

    /** 未完成状态码（1 待执行 / 2 进行中 / 3 待确认），用于负载统计 */
    private static final List<Integer> ACTIVE_STATUS_CODES = List.of(
            PickupDispatchTaskStatus.PENDING.getCode(),
            PickupDispatchTaskStatus.PROCESSING.getCode(),
            PickupDispatchTaskStatus.CONFIRM.getCode());

    /** 系统操作人（自动兜底留痕用，非真实用户） */
    private static final long SYSTEM_OPERATOR_ID = 0L;

    private final TaskPickupDispatchMapper pickupDispatchTaskMapper;
    private final UserFeign userFeign;

    /** 超时阈值（分钟）：创建后超过该时长仍未分配即纳入兜底；Nacos 可覆盖 */
    @Value("${pickup.auto-dispatch.overdue-minutes:15}")
    private long overdueMinutes;

    public AutoDispatchFallbackServiceImpl(TaskPickupDispatchMapper pickupDispatchTaskMapper,
                                           UserFeign userFeign) {
        this.pickupDispatchTaskMapper = pickupDispatchTaskMapper;
        this.userFeign = userFeign;
    }

    @Override
    public AutoDispatchResultDTO scanAndAssign(int limit) {
        AutoDispatchResultDTO result = new AutoDispatchResultDTO();
        int batchLimit = Math.max(1, limit);
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(Math.max(1, overdueMinutes));

        List<TaskPickupDispatch> tasks = pickupDispatchTaskMapper.selectList(
                new LambdaQueryWrapper<TaskPickupDispatch>()
                        .in(TaskPickupDispatch::getAssignedStatus,
                                PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode(),
                                PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode())
                        .lt(TaskPickupDispatch::getCreateTime, deadline)
                        .orderByAsc(TaskPickupDispatch::getId)
                        .last("limit " + batchLimit));
        if (tasks.isEmpty()) {
            return result;
        }
        result.setScanned(tasks.size());

        // 按网点分组；无 org_id 的任务无法定位候选人，直接转待人工
        Map<Long, List<TaskPickupDispatch>> byOrg = new HashMap<>();
        List<TaskPickupDispatch> noOrgTasks = new ArrayList<>();
        for (TaskPickupDispatch task : tasks) {
            if (task.getOrgId() == null) {
                noOrgTasks.add(task);
            } else {
                byOrg.computeIfAbsent(task.getOrgId(), key -> new ArrayList<>()).add(task);
            }
        }
        for (TaskPickupDispatch task : noOrgTasks) {
            markManualRequired(task, result);
        }

        // 逐网点取候选人（失败降级为空名单 → 转人工，不影响其它网点）
        Map<Long, List<UserDTO>> couriersByOrg = new HashMap<>();
        Set<Long> candidateIds = new HashSet<>();
        for (Long orgId : byOrg.keySet()) {
            List<UserDTO> couriers = listCouriers(orgId);
            couriersByOrg.put(orgId, couriers);
            couriers.forEach(courier -> candidateIds.add(courier.getId()));
        }

        // 批量统计负载：名下未完成任务数（一次查询内存计数，避免逐人查库）
        Map<Long, Long> loadMap = countActiveTasks(candidateIds);

        byOrg.forEach((orgId, orgTasks) -> {
            List<UserDTO> couriers = couriersByOrg.get(orgId);
            if (couriers.isEmpty()) {
                log.warn("[自动派兜底] 网点{}无可用快递员，{}条任务转待人工", orgId, orgTasks.size());
                orgTasks.forEach(task -> markManualRequired(task, result));
                return;
            }
            UserDTO picked = pickCourier(couriers, loadMap);
            if (picked == null) {
                orgTasks.forEach(task -> markManualRequired(task, result));
                return;
            }
            orgTasks.forEach(task -> assignToCourier(task, picked, result));
        });

        log.info("[自动派兜底] 本轮完成：扫描{}，指派{}，转待人工{}，冲突{}，异常{}",
                result.getScanned(), result.getAssigned(), result.getManualRequired(),
                result.getConflict(), result.getFailed());
        return result;
    }

    /**
     * 从候选快递员中选负载最低者；负载并列取 id 小者，保证结果稳定。
     * 包内可见以便单测直接锁定选人口径。
     */
    UserDTO pickCourier(List<UserDTO> couriers, Map<Long, Long> loadMap) {
        return couriers.stream()
                .min(Comparator
                        .comparingLong((UserDTO courier) -> loadMap.getOrDefault(courier.getId(), 0L))
                        .thenComparing(UserDTO::getId))
                .orElse(null);
    }

    /**
     * 取指定网点的可用快递员（岗位＝快递员且启用）；远程失败按空名单降级并告警。
     */
    private List<UserDTO> listCouriers(Long orgId) {
        try {
            List<UserDTO> users = userFeign.list(null, StaticStation.COURIER_ID, null, orgId);
            if (users == null || users.isEmpty()) {
                return List.of();
            }
            return users.stream()
                    .filter(user -> user != null && user.getId() != null)
                    .filter(user -> Boolean.TRUE.equals(user.getStatus()))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("[自动派兜底] 取网点{}快递员失败，本轮按无候选人处理: {}", orgId, e.getMessage());
            return List.of();
        }
    }

    /**
     * 统计一批快递员名下「未完成」任务数（状态 1/2/3）。
     */
    private Map<Long, Long> countActiveTasks(Set<Long> courierIds) {
        if (courierIds.isEmpty()) {
            return Map.of();
        }
        List<TaskPickupDispatch> active = pickupDispatchTaskMapper.selectList(
                new LambdaQueryWrapper<TaskPickupDispatch>()
                        .select(TaskPickupDispatch::getCourierId)
                        .in(TaskPickupDispatch::getCourierId, courierIds)
                        .in(TaskPickupDispatch::getStatus, ACTIVE_STATUS_CODES));
        return active.stream()
                .filter(task -> task.getCourierId() != null)
                .collect(Collectors.groupingBy(TaskPickupDispatch::getCourierId, Collectors.counting()));
    }

    /**
     * CAS 指派给指定快递员：仅在分配状态仍为原值时写入，防并发重复派。
     */
    private void assignToCourier(TaskPickupDispatch task, UserDTO courier, AutoDispatchResultDTO result) {
        try {
            boolean ok = pickupDispatchTaskMapper.update(null,
                    new LambdaUpdateWrapper<TaskPickupDispatch>()
                            .set(TaskPickupDispatch::getCourierId, courier.getId())
                            .set(TaskPickupDispatch::getAssignedStatus,
                                    PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode())
                            .set(TaskPickupDispatch::getUpdateBy, SYSTEM_OPERATOR_ID)
                            .set(TaskPickupDispatch::getUpdateTime, LocalDateTime.now())
                            .eq(TaskPickupDispatch::getId, task.getId())
                            .eq(TaskPickupDispatch::getAssignedStatus, task.getAssignedStatus())
                            .and(wrapper -> wrapper.isNull(TaskPickupDispatch::getCourierId)
                                    .or().eq(TaskPickupDispatch::getCourierId, courier.getId()))) > 0;
            if (ok) {
                result.setAssigned(result.getAssigned() + 1);
            } else {
                result.setConflict(result.getConflict() + 1);
                log.warn("[自动派兜底] 任务{}已被并发改派，跳过", task.getId());
            }
        } catch (Exception e) {
            result.setFailed(result.getFailed() + 1);
            log.error("[自动派兜底] 任务{}指派给快递员{}异常: {}", task.getId(), courier.getId(), e.getMessage(), e);
        }
    }

    /**
     * 置为「待人工分配」：仅在仍是「待分配(1)」时转换；已是 3 的保持不变。
     */
    private void markManualRequired(TaskPickupDispatch task, AutoDispatchResultDTO result) {
        result.setManualRequired(result.getManualRequired() + 1);
        if (!PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode().equals(task.getAssignedStatus())) {
            return;
        }
        try {
            boolean ok = pickupDispatchTaskMapper.update(null,
                    new LambdaUpdateWrapper<TaskPickupDispatch>()
                            .set(TaskPickupDispatch::getAssignedStatus,
                                    PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode())
                            .set(TaskPickupDispatch::getUpdateBy, SYSTEM_OPERATOR_ID)
                            .set(TaskPickupDispatch::getUpdateTime, LocalDateTime.now())
                            .eq(TaskPickupDispatch::getId, task.getId())
                            .eq(TaskPickupDispatch::getAssignedStatus, task.getAssignedStatus())) > 0;
            if (!ok) {
                result.setConflict(result.getConflict() + 1);
                log.warn("[自动派兜底] 任务{}转待人工冲突，跳过", task.getId());
            }
        } catch (Exception e) {
            result.setFailed(result.getFailed() + 1);
            log.error("[自动派兜底] 任务{}转待人工异常: {}", task.getId(), e.getMessage(), e);
        }
    }
}
