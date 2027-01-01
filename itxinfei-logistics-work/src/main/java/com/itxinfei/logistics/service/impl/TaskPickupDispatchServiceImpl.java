package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TerminalRoutePlanPointDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.mapper.TaskPickupDispatchMapper;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 取件、派件任务信息表 服务实现类
 */
@Slf4j
@Service
public class TaskPickupDispatchServiceImpl
        extends ServiceImpl<TaskPickupDispatchMapper, TaskPickupDispatch>
        implements ITaskPickupDispatchService {

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    /** 末端停靠点坐标解析（sys_org 经纬度）；失败降级为无坐标，不阻断路线查询 */
    @Autowired
    private OrgFeign orgFeign;

    /** 抢单开关等配置读取（DynamicConfigService 约 30s 热生效，缺 key 回落默认值） */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    /** 抢单池总开关：false 时关闭抢单入口与抢单动作，仅保留手动派 + 自动派兜底 */
    private static final String CFG_GRAB_ENABLED = "pickup.grab.enabled";

    /**
     * 修改取派件任务（重写以接入状态流转校验，D7）
     *
     * <p>揽收、交件、接件、妥投、取消等所有状态变更最终都经过 {@code updateById}，
     * 在此统一校验状态流转；仅当 status 真正发生变化时才校验，避免普通字段更新被误拦截。</p>
     *
     * @param taskPickupDispatch 待更新的任务（需包含 id）
     * @return 是否更新成功；状态流转非法时返回 false 并记录错误日志
     */
    @Override
    public boolean updateById(TaskPickupDispatch taskPickupDispatch) {
        if (taskPickupDispatch == null || taskPickupDispatch.getId() == null) {
            log.warn("取派件任务更新失败：任务ID为空");
            return false;
        }

        // 读取当前持久化状态，用于校验流转合法性
        TaskPickupDispatch existing = getById(taskPickupDispatch.getId());
        if (existing == null) {
            log.warn("取派件任务[{}]不存在，无法更新", taskPickupDispatch.getId());
            return false;
        }

        // 仅在 status 发生变化时校验（D7：防 CANCELLED 被接件/妥投重新激活、防终态倒退）
        Integer newStatus = taskPickupDispatch.getStatus();
        if (newStatus != null && !newStatus.equals(existing.getStatus())) {
            if (!stateTransitionValidator.validatePickupDispatchTaskTransition(existing.getStatus(), newStatus)) {
                log.error("取派件任务[{}]状态流转非法：当前状态[{}]不能流转到[{}]",
                    taskPickupDispatch.getId(), existing.getStatus(), newStatus);
                return false;
            }
        }

        // 条件写：只允许在「状态/分配状态」仍是刚读到的值时更新，防并发丢失更新（P2-#18）
        LambdaUpdateWrapper<TaskPickupDispatch> update = new LambdaUpdateWrapper<>();
        update.eq(TaskPickupDispatch::getId, existing.getId())
                .eq(TaskPickupDispatch::getStatus, existing.getStatus())
                .eq(TaskPickupDispatch::getAssignedStatus, existing.getAssignedStatus());
        if (!super.update(taskPickupDispatch, update)) {
            log.warn("取派件任务[{}]并发更新冲突：状态/分配状态已被其它请求改变，本次更新丢弃",
                    taskPickupDispatch.getId());
            return false;
        }
        return true;
    }

    @Override
    public TaskPickupDispatch saveTaskPickupDispatch(TaskPickupDispatch taskPickupDispatch) {
        // 同一订单同类型只允许一条任务（uk_order_task_type 兜底并发）
        if (taskPickupDispatch.getOrderId() != null && taskPickupDispatch.getTaskType() != null) {
            Long dup = lambdaQuery()
                    .eq(TaskPickupDispatch::getOrderId, taskPickupDispatch.getOrderId())
                    .eq(TaskPickupDispatch::getTaskType, taskPickupDispatch.getTaskType())
                    .count();
            if (dup != null && dup > 0) {
                throw new IllegalArgumentException("该订单已存在同类型取派件任务：orderId="
                        + taskPickupDispatch.getOrderId() + ", taskType=" + taskPickupDispatch.getTaskType());
            }
        }
        // Long 雪花主键由 @TableId(ASSIGN_ID) 自动生成
        taskPickupDispatch.setCreateTime(LocalDateTime.now());
        taskPickupDispatch.setStatus(PickupDispatchTaskStatus.PENDING.getCode());
        taskPickupDispatch.setAssignedStatus(PickupDispatchTaskAssignedStatus.TO_BE_DISTRIBUTED.getCode());
        try {
            save(taskPickupDispatch);
        } catch (DuplicateKeyException e) {
            // 并发新增撞唯一键（含已软删的历史任务仍占键），转成业务提示而不是 500
            log.info("取派件任务并发新增触发唯一键: orderId={}, taskType={}",
                    taskPickupDispatch.getOrderId(), taskPickupDispatch.getTaskType());
            throw new IllegalArgumentException("该订单已存在同类型取派件任务：orderId="
                    + taskPickupDispatch.getOrderId() + ", taskType=" + taskPickupDispatch.getTaskType());
        }
        return taskPickupDispatch;
    }

    @Override
    public IPage<TaskPickupDispatch> findByPage(Integer page, Integer pageSize,
                                                TaskPickupDispatch dispatch) {
        Page<TaskPickupDispatch> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<TaskPickupDispatch> wrapper = new LambdaQueryWrapper<>();
        if (dispatch.getCourierId() != null) {
            wrapper.eq(TaskPickupDispatch::getCourierId, dispatch.getCourierId());
        }
        if (dispatch.getAssignedStatus() != null) {
            wrapper.eq(TaskPickupDispatch::getAssignedStatus, dispatch.getAssignedStatus());
        }
        if (dispatch.getTaskType() != null) {
            wrapper.eq(TaskPickupDispatch::getTaskType, dispatch.getTaskType());
        }
        if (dispatch.getStatus() != null) {
            wrapper.eq(TaskPickupDispatch::getStatus, dispatch.getStatus());
        }
        wrapper.orderByDesc(TaskPickupDispatch::getId);
        return page(iPage, wrapper);
    }

    @Override
    public List<TaskPickupDispatch> findAll(List<Long> ids, List<Long> orderIds,
                                            TaskPickupDispatch dispatch) {
        LambdaQueryWrapper<TaskPickupDispatch> wrapper = new LambdaQueryWrapper<>();
        if (ids != null && !ids.isEmpty()) {
            wrapper.in(TaskPickupDispatch::getId, ids);
        }
        if (orderIds != null && !orderIds.isEmpty()) {
            wrapper.in(TaskPickupDispatch::getOrderId, orderIds);
        }
        if (dispatch.getAssignedStatus() != null) {
            wrapper.eq(TaskPickupDispatch::getAssignedStatus, dispatch.getAssignedStatus());
        }
        if (dispatch.getTaskType() != null) {
            wrapper.eq(TaskPickupDispatch::getTaskType, dispatch.getTaskType());
        }
        if (dispatch.getStatus() != null) {
            wrapper.eq(TaskPickupDispatch::getStatus, dispatch.getStatus());
        }
        if (dispatch.getOrderId() != null) {
            wrapper.eq(TaskPickupDispatch::getOrderId, dispatch.getOrderId());
        }
        wrapper.orderByDesc(TaskPickupDispatch::getId);
        return list(wrapper);
    }

    /**
     * 查快递员当前剩余末端停靠点（口径见接口声明）。
     *
     * <p>刻意不做「有坐标排前」的重排：返回顺序就是当前计划顺序（route_seq），
     * 是否可参与求解由调用方判断——重排计划顺序是 TerminalRouteSolver 的职责，
     * 这里只如实读出库里的顺序。</p>
     */
    @Override
    public List<CourierRoutePointDTO> listCourierRoutePoints(Long courierId) {
        if (courierId == null) {
            return Collections.emptyList();
        }
        // 剩余点 = 未完成（待执行/进行中/待确认）；未排线的 NULL 顺序号排最后，同序按 id 升序兜底
        List<TaskPickupDispatch> tasks = lambdaQuery()
                .eq(TaskPickupDispatch::getCourierId, courierId)
                .in(TaskPickupDispatch::getStatus,
                        PickupDispatchTaskStatus.PENDING.getCode(),
                        PickupDispatchTaskStatus.PROCESSING.getCode(),
                        PickupDispatchTaskStatus.CONFIRM.getCode())
                .last("ORDER BY (route_seq IS NULL) ASC, route_seq ASC, id ASC")
                .list();
        if (tasks.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> orgIds = tasks.stream()
                .map(TaskPickupDispatch::getOrgId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, OrgDTO> orgMap = loadOrgMap(orgIds);

        return tasks.stream().map(task -> {
            CourierRoutePointDTO point = new CourierRoutePointDTO();
            point.setTaskId(task.getId());
            point.setOrderId(task.getOrderId());
            point.setTaskType(task.getTaskType());
            point.setStatus(task.getStatus());
            point.setSeq(task.getRouteSeq());
            point.setOrgId(task.getOrgId());
            OrgDTO org = task.getOrgId() == null ? null : orgMap.get(task.getOrgId());
            if (org != null) {
                point.setOrgName(org.getName());
                point.setLng(org.getLongitude());
                point.setLat(org.getLatitude());
            }
            return point;
        }).collect(Collectors.toList());
    }

    /**
     * 抢单（DIS-01 / D-56）：同网点「待人工分配」任务由快递员自助抢领。
     *
     * <p>只处理兜底场景产生的任务（{@code assigned_status=3}，由自动派兜底找不到候选人时置位），
     * 手动派与自动派兜底路径完全不受影响；更新用条件写防并发重复抢。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public TaskPickupDispatch grab(Long id, Long courierId, Long orgId) {
        if (id == null) {
            throw new IllegalArgumentException("任务ID不能为空");
        }
        if (courierId == null) {
            throw new IllegalArgumentException("无法确定快递员身份");
        }
        if (orgId == null) {
            throw new IllegalArgumentException("无法确定快递员所属网点，暂不能抢单");
        }
        if (!cfgBool(CFG_GRAB_ENABLED, true)) {
            throw new IllegalArgumentException("抢单功能未开启");
        }
        TaskPickupDispatch task = getById(id);
        if (task == null) {
            throw new IllegalArgumentException("任务不存在或已删除");
        }
        if (!orgId.equals(task.getOrgId())) {
            throw new IllegalArgumentException("该任务不属于您的网点，不可抢单");
        }
        if (task.getCourierId() != null
                || !PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode().equals(task.getAssignedStatus())) {
            throw new IllegalArgumentException("任务已被抢走或已指派");
        }
        if (!PickupDispatchTaskStatus.PENDING.getCode().equals(task.getStatus())) {
            throw new IllegalArgumentException("任务已不是待执行状态，不可抢单");
        }
        LambdaUpdateWrapper<TaskPickupDispatch> update = new LambdaUpdateWrapper<TaskPickupDispatch>()
                .eq(TaskPickupDispatch::getId, id)
                .eq(TaskPickupDispatch::getAssignedStatus,
                        PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode())
                .isNull(TaskPickupDispatch::getCourierId)
                .eq(TaskPickupDispatch::getStatus, PickupDispatchTaskStatus.PENDING.getCode())
                .set(TaskPickupDispatch::getAssignedStatus, PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode())
                .set(TaskPickupDispatch::getCourierId, courierId)
                .set(TaskPickupDispatch::getUpdateTime, LocalDateTime.now());
        if (baseMapper.update(null, update) <= 0) {
            log.info("[抢单] 任务{}条件更新未命中（已被抢走/改派）: courierId={}, orgId={}", id, courierId, orgId);
            throw new IllegalArgumentException("任务已被抢走或已指派");
        }
        task.setAssignedStatus(PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode());
        task.setCourierId(courierId);
        log.info("[抢单] 任务{}抢单成功: courierId={}, orgId={}", id, courierId, orgId);
        return task;
    }

    /** 读布尔配置，失败或空回落默认值（与拆合单配置读取同口径） */
    private boolean cfgBool(String key, boolean defaultValue) {
        if (dynamicConfigService == null) {
            return defaultValue;
        }
        try {
            String value = dynamicConfigService.get(key, String.valueOf(defaultValue));
            if (!StringUtils.hasText(value)) {
                return defaultValue;
            }
            value = value.trim();
            return "true".equalsIgnoreCase(value) || "1".equals(value);
        } catch (Exception e) {
            log.warn("[抢单] 读取配置 {} 失败，回落默认值 {}: {}", key, defaultValue, e.getMessage());
            return defaultValue;
        }
    }

    /**
     * 批量取网点坐标；auth 不可用一律降级为空 map（调用方按「无坐标」处理），不抛异常。
     */
    private Map<Long, OrgDTO> loadOrgMap(List<Long> orgIds) {
        if (orgIds.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            List<OrgDTO> orgs = orgFeign.list(null, orgIds, null, null, null);
            if (orgs == null || orgs.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<Long, OrgDTO> map = new HashMap<>();
            for (OrgDTO org : orgs) {
                if (org != null && org.getId() != null) {
                    map.put(org.getId(), org);
                }
            }
            return map;
        } catch (Exception e) {
            log.warn("[末端路线] 网点坐标解析失败（降级为无坐标）: orgIds={}", orgIds, e);
            return Collections.emptyMap();
        }
    }

    /**
     * 回写末端路线顺序（口径见接口声明）。
     *
     * <p>用条件更新（id + courier_id + 状态白名单）而不是先查后改：
     * 既避免并发下读到旧状态，也保证「不属于该快递员/已终结」的行不会被误写。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int saveCourierRoutePlan(Long courierId, List<TerminalRoutePlanPointDTO> points) {
        if (courierId == null || points == null || points.isEmpty()) {
            return 0;
        }
        Set<Integer> editable = Set.of(
                PickupDispatchTaskStatus.PENDING.getCode(),
                PickupDispatchTaskStatus.PROCESSING.getCode(),
                PickupDispatchTaskStatus.CONFIRM.getCode());

        List<TerminalRoutePlanPointDTO> valid = new ArrayList<>();
        for (TerminalRoutePlanPointDTO point : points) {
            if (point == null || point.getTaskId() == null || point.getSeq() == null
                    || point.getSeq() < 1) {
                log.warn("[末端路线] 回写项非法，跳过: courierId={}, point={}", courierId, point);
                continue;
            }
            valid.add(point);
        }
        if (valid.isEmpty()) {
            return 0;
        }

        int updated = 0;
        for (TerminalRoutePlanPointDTO point : valid) {
            LambdaUpdateWrapper<TaskPickupDispatch> wrapper = new LambdaUpdateWrapper<TaskPickupDispatch>()
                    .eq(TaskPickupDispatch::getId, point.getTaskId())
                    .eq(TaskPickupDispatch::getCourierId, courierId)
                    .in(TaskPickupDispatch::getStatus, editable)
                    .set(TaskPickupDispatch::getRouteSeq, point.getSeq())
                    .set(TaskPickupDispatch::getPlannedArriveTime, point.getPlannedArriveTime());
            if (baseMapper.update(null, wrapper) > 0) {
                updated++;
            } else {
                log.warn("[末端路线] 回写未命中（任务不存在/不属于该快递员/已终结），跳过: courierId={}, taskId={}, seq={}",
                        courierId, point.getTaskId(), point.getSeq());
            }
        }
        log.info("[末端路线] 回写完成: courierId={}, 请求={}, 生效={}", courierId, valid.size(), updated);
        return updated;
    }
}
