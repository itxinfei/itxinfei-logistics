package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.OrderLineTripsTruckDriverDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanSource;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskAssignedStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.service.IBusinessOperationService;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.utils.IdConvert;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 配载落库编排实现（C8《77》§8.8-4）
 *
 * <p>职责：把配载引擎输出的可行分配项交给 WORK confirm（WORK 本地事务创建运单/任务/关联/方案/清单/
 * 司机作业单），成功后再回写 OMS 订单状态与运输任务计划时间；失败登记异常单转人工并补偿。</p>
 *
 * <p>已删除原「先建无资源任务」逻辑，不再固定 {@code setLoadingStatus(HALF)}：装载状态由
 * WORK confirm 按真实货量利用率计算回写。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@Service
public class BusinessOperationServiceImpl implements IBusinessOperationService {

    @Autowired
    private LoadPlanFeign loadPlanFeign;

    @Autowired
    private TransportOrderFeign transportOrderFeign;

    @Autowired
    private OrderFeign orderFeign;

    @Autowired
    private TransportTaskFeign transportTaskFeign;

    @Autowired
    private TransportLineFeign transportLineFeign;

    /** 网点坐标来源（《79》卡 H-3：自动调度建任务时同样要把起终点坐标落到运输任务） */
    @Autowired
    private OrgFeign orgFeign;

    @Autowired
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    @Override
    public void confirmLoadPlans(List<OrderLineTripsTruckDriverDTO> assignments, Long orgId) {
        if (CollectionUtils.isEmpty(assignments)) {
            return;
        }
        for (OrderLineTripsTruckDriverDTO assignment : assignments) {
            try {
                confirmOne(assignment, orgId);
            } catch (Exception e) {
                log.error("[C8] 分配项确认失败，登记异常单转人工: line={}, truck={}, err={}",
                        assignment.getTransportLineId(),
                        assignment.getTripsTruckDriverDTO() == null
                                ? null : assignment.getTripsTruckDriverDTO().getTruckId(), e.getMessage());
                registerManual(assignment, orgId, "自动配载确认失败：" + e.getMessage());
            }
        }
    }

    /**
     * 单条分配项：幂等复用 → WORK confirm → OMS 推进 → 任务 enrichment；任一步失败均补偿并登记人工
     */
    private void confirmOne(OrderLineTripsTruckDriverDTO assignment, Long orgId) {
        List<String> assignedOrderIds = assignment.getCargoItems() == null ? new ArrayList<>()
                : assignment.getCargoItems().stream()
                        .map(LoadCargoItem::getOrderId)
                        .filter(StringUtils::isNotBlank)
                        .distinct()
                        .collect(Collectors.toList());
        if (assignedOrderIds.isEmpty()) {
            // 引擎不会产出无订单ID的分配项；真出现说明上游数据异常，必须转人工而不是静默丢单
            registerManualFallback(assignment, orgId, "分配项缺少订单ID，需人工核查");
            return;
        }

        // D3 幂等：本线运单已关联未终态任务时复用该任务，避免整链重试产生孤儿任务
        Long reusableTaskId = findReusableTaskId(assignedOrderIds);

        // 若复用任务已有有效方案（历史重试），直接视为已确认，仅补 OMS/任务回写
        if (reusableTaskId != null && hasEffectivePlan(reusableTaskId)) {
            log.info("[C8][D3] 任务[{}]已存在有效配载方案，跳过重复确认", reusableTaskId);
            advanceNewOrders(assignment, orgId, assignedOrderIds);
            enrichTask(assignment, reusableTaskId);
            return;
        }

        LoadPlanConfirmDTO dto = buildConfirmDTO(assignment, reusableTaskId);
        Result result = loadPlanFeign.confirm(dto);
        Long planId = extractPlanId(result);
        Long taskId = extractTaskId(result);
        if (planId == null || taskId == null) {
            String msg = result == null ? "itxinfei-logistics-work 无响应" : String.valueOf(result.get("msg"));
            throw new XfException("WORK 配载确认失败：" + msg);
        }
        log.info("[C8] 配载方案确认成功: planId={}, taskId={}, 订单数={}", planId, taskId, assignedOrderIds.size());

        // OMS 新订单 网点入库(4)→待装车(5)；失败必须取消方案并复位运单调度标记
        try {
            advanceNewOrders(assignment, orgId, assignedOrderIds);
        } catch (Exception e) {
            compensateAfterOmsFailure(planId, assignedOrderIds);
            throw new XfException("OMS 订单状态回写失败，已取消方案并转人工：" + e.getMessage());
        }
        enrichTask(assignment, taskId);
    }

    /**
     * 组装 WORK confirm 入参（后端会按真实货量重算容量，这里只传快照与明细）
     */
    private LoadPlanConfirmDTO buildConfirmDTO(OrderLineTripsTruckDriverDTO assignment, Long reusableTaskId) {
        LoadPlanConfirmDTO dto = new LoadPlanConfirmDTO();
        dto.setTaskId(reusableTaskId);
        dto.setClassifyId(assignment.getClassifyId());
        dto.setTransportLineId(IdConvert.toLong(assignment.getTransportLineId()));
        dto.setStartOrgId(assignment.getStartOrgId());
        dto.setEndOrgId(assignment.getEndOrgId());
        fillOrgCoordinates(dto, assignment.getStartOrgId(), assignment.getEndOrgId());
        if (assignment.getTripsTruckDriverDTO() != null) {
            dto.setTripsId(IdConvert.toLong(assignment.getTripsTruckDriverDTO().getTripsId()));
            dto.setTruckId(IdConvert.toLong(assignment.getTripsTruckDriverDTO().getTruckId()));
            dto.setDriverId(assignment.getTripsTruckDriverDTO().getDriverId());
        }
        // FEAT-007：外协车把承运商落进任务，供应付归集（自有车为 null）
        dto.setCarrierId(assignment.getCarrierId());
        dto.setTruckTypeId(assignment.getTruckTypeId());
        dto.setSource(LoadPlanSource.AUTO_DISPATCH.getCode());
        dto.setPlanDepartureTime(assignment.getDepartureTime());
        dto.setAllowableLoad(assignment.getAllowableLoad());
        dto.setAllowableVolume(assignment.getAllowableVolume());
        dto.setMeasureLong(assignment.getMeasureLong());
        dto.setMeasureWidth(assignment.getMeasureWidth());
        dto.setMeasureHigh(assignment.getMeasureHigh());
        dto.setRemark("自动调度配载");

        List<LoadPlanConfirmDTO.Item> items = new ArrayList<>();
        int seq = 1;
        if (assignment.getCargoItems() != null) {
            for (LoadCargoItem item : assignment.getCargoItems()) {
                LoadPlanConfirmDTO.Item confirmItem = new LoadPlanConfirmDTO.Item();
                confirmItem.setOrderId(IdConvert.toLong(item.getOrderId()));
                confirmItem.setQuantity(item.getQuantity());
                confirmItem.setWeight(item.getWeight());
                confirmItem.setVolume(item.getVolume());
                confirmItem.setLoadSeq(seq++);
                items.add(confirmItem);
            }
        }
        dto.setOrders(items);
        return dto;
    }

    /**
     * 按起止网点补起终点坐标（《79》卡 H-3 / TRK-04）
     *
     * <p>为什么自动调度也得补：轨迹消费端判"到场"只看 work_task_transport 的终点坐标，
     * WORK 又没有网点数据访问能力。这里是自动调度唯一建任务入口，不补则自动派出的任务
     * 终点坐标恒 NULL，到场自动打卡永远不触发（历史上只有模拟数据会写坐标）。</p>
     *
     * <p>失败降级：网点未维护坐标或 auth 服务抖动只记 warn，不阻断自动调度。</p>
     */
    private void fillOrgCoordinates(LoadPlanConfirmDTO dto, Long startOrgId, Long endOrgId) {
        try {
            if (startOrgId != null) {
                OrgDTO startOrg = orgFeign.get(startOrgId);
                if (startOrg != null) {
                    dto.setPickupLongitude(toDecimal(startOrg.getLongitude()));
                    dto.setPickupLatitude(toDecimal(startOrg.getLatitude()));
                }
            }
            if (endOrgId != null) {
                OrgDTO endOrg = orgFeign.get(endOrgId);
                if (endOrg != null) {
                    dto.setDeliverLongitude(toDecimal(endOrg.getLongitude()));
                    dto.setDeliverLatitude(toDecimal(endOrg.getLatitude()));
                }
            }
        } catch (Exception e) {
            log.warn("[C8] 自动调度网点坐标补全失败（已降级，不影响建单）: startOrg={}, endOrg={}",
                    startOrgId, endOrgId, e.getMessage());
        }
    }

    /** OrgDTO 的经纬度是字符串（网点维护时手工录入），解析失败返回 null 走"无坐标"降级 */
    private BigDecimal toDecimal(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            log.warn("[C8] 网点坐标格式非法，忽略: {}", value);
            return null;
        }
    }

    /**
     * 查本批运单关联的未终态运输任务（D3 复用口径）
     */
    private Long findReusableTaskId(List<String> orderIds) {
        List<Long> orderIdLongs = orderIds.stream().map(IdConvert::toLong).filter(Objects::nonNull).collect(Collectors.toList());
        if (orderIdLongs.isEmpty()) {
            return null;
        }
        List<TransportOrderDTO> transportOrders = transportOrderFeign.findByOrderIds(orderIdLongs);
        if (CollectionUtils.isEmpty(transportOrders)) {
            return null;
        }
        Set<Long> seen = new LinkedHashSet<>();
        for (TransportOrderDTO transportOrder : transportOrders) {
            if (transportOrder == null || transportOrder.getId() == null || !seen.add(transportOrder.getId())) {
                continue;
            }
            List<TaskTransportDTO> tasks = transportTaskFeign.findAllByOrderIdOrTaskId(transportOrder.getId(), null);
            if (CollectionUtils.isEmpty(tasks)) {
                continue;
            }
            TaskTransportDTO active = tasks.stream()
                    .filter(t -> t.getId() != null && !isFinalTransportTaskStatus(t.getStatus()))
                    .findFirst().orElse(null);
            if (active != null) {
                log.info("[C8][D3] 运单[{}]命中未终态任务[{}]，复用该任务", transportOrder.getId(), active.getId());
                return active.getId();
            }
        }
        return null;
    }

    /**
     * 任务是否已有有效配载方案（非 CANCELLED）；用于整链重试幂等
     */
    private boolean hasEffectivePlan(Long taskId) {
        try {
            Result r = loadPlanFeign.task(taskId);
            return r != null && r.get("data") != null;
        } catch (Exception e) {
            log.warn("[C8] 查询任务[{}]配载方案失败，按无方案处理: {}", taskId, e.getMessage());
            return false;
        }
    }

    /**
     * OMS 新订单（分组 startOrgId==currentOrgId）由 网点入库(4) 推进到 待装车(5)。
     * Feign fallback 吞错返回 null 时显式转错，进入上方补偿。
     */
    private void advanceNewOrders(OrderLineTripsTruckDriverDTO assignment, Long orgId, List<String> assignedOrderIds) {
        Set<String> assigned = new LinkedHashSet<>(assignedOrderIds);
        Set<String> newOrderIds = new LinkedHashSet<>();
        if (!CollectionUtils.isEmpty(assignment.getOrders())) {
            for (OrderClassifyGroupDTO group : assignment.getOrders()) {
                if (group != null && group.isNew() && !CollectionUtils.isEmpty(group.getOrders())) {
                    for (String orderId : group.getOrders()) {
                        if (assigned.contains(orderId)) {
                            newOrderIds.add(orderId);
                        }
                    }
                }
            }
        }
        for (String orderId : newOrderIds) {
            OrderDTO update = new OrderDTO();
            update.setStatus(OrderStatus.FOR_LOADING.getCode());
            OrderDTO updated = orderFeign.updateById(orderId, update);
            if (updated == null) {
                throw new XfException("订单[" + orderId + "]状态推进失败（itxinfei-logistics-oms 不可用）");
            }
        }
        if (!newOrderIds.isEmpty()) {
            log.info("[C8] OMS 新订单推进为待装车: {}", newOrderIds);
        }
    }

    /**
     * 补偿：OMS 回写失败后取消 WORK 方案并复位运单调度标记，避免"WORK 已派车、OMS 仍入库"
     *
     * <p><b>已知残余风险（R-dispatch-0015，只登记不改语义）</b>：OMS 回写是逐单循环，
     * 若在中途失败，前面已经成功的订单已是「待装车」，本方法只能取消 WORK 方案 + 复位运单调度标记，
     * <b>无法回滚已写进 OMS 的状态</b>，会留下少量「订单已推进、计划已取消」的不一致，
     * 只能靠对账或人工核查发现。彻底修复需要 Saga / 可靠消息等架构级改造，另行评估。</p>
     */
    private void compensateAfterOmsFailure(Long planId, List<String> orderIds) {
        try {
            Result cancelResult = loadPlanFeign.cancel(planId, "OMS 订单状态回写失败，自动补偿取消");
            if (cancelResult == null || !Integer.valueOf(0).equals(cancelResult.get("code"))) {
                // fallback 只返回 Result.error 不抛错，必须判 code，否则会出现“假补偿成功”
                log.error("[C8] 方案[{}]补偿取消未成功，需人工核查: {}", planId,
                        cancelResult == null ? "itxinfei-logistics-work 无响应" : cancelResult.get("msg"));
            } else {
                log.warn("[C8] 方案[{}]已补偿取消", planId);
            }
        } catch (Exception e) {
            log.error("[C8] 方案[{}]补偿取消失败，需人工核查", planId, e);
        }
        List<Long> orderIdLongs = orderIds.stream().map(IdConvert::toLong).filter(Objects::nonNull).collect(Collectors.toList());
        if (orderIdLongs.isEmpty()) {
            return;
        }
        List<TransportOrderDTO> transportOrders = transportOrderFeign.findByOrderIds(orderIdLongs);
        if (CollectionUtils.isEmpty(transportOrders)) {
            return;
        }
        for (TransportOrderDTO transportOrder : transportOrders) {
            if (transportOrder == null || transportOrder.getId() == null) {
                continue;
            }
            try {
                TransportOrderDTO reset = new TransportOrderDTO();
                reset.setId(transportOrder.getId());
                reset.setSchedulingStatus(TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode());
                transportOrderFeign.updateById(transportOrder.getId(), reset);
            } catch (Exception ex) {
                log.error("[C8] 补偿复位运单[{}]失败，需人工核查", transportOrder.getId(), ex);
            }
        }
    }

    /**
     * 任务 enrichment：置已分配/待人工分配，补计划提货/到达/交付时间（confirm 只写计划发车时间）
     */
    private void enrichTask(OrderLineTripsTruckDriverDTO assignment, Long taskId) {
        TaskTransportDTO update = new TaskTransportDTO();
        update.setAssignedStatus(assignment.getTripsTruckDriverDTO() != null
                        && assignment.getTripsTruckDriverDTO().getDriverId() != null
                ? TransportTaskAssignedStatus.DISTRIBUTED.getCode()
                : TransportTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode());
        LocalDateTime departure = assignment.getDepartureTime();
        update.setPlanPickUpTime(departure);
        Long lineId = IdConvert.toLong(assignment.getTransportLineId());
        LocalDateTime arrival = null;
        if (lineId != null && departure != null) {
            TransportLineDto line = transportLineFeign.fineById(IdConvert.toStr(lineId));
            if (line != null && line.getEstimatedTime() != null) {
                arrival = departure.plusMinutes(line.getEstimatedTime().longValue());
            }
        }
        update.setPlanArrivalTime(arrival);
        update.setPlanDeliveryTime(arrival);
        TaskTransportDTO updated = transportTaskFeign.updateById(taskId, update);
        if (updated == null) {
            // D5（G-5）：Feign fallback 吞错后返回 null，此前仅 alert 后 return，
            // 结果是任务停在「未分配」而调用方以为已成功，人工兜底队列也收不到这条。
            // 这里改为抛错：① confirmLoadPlans 捕获后 registerManual 登记异常单，运营能在队列里看到；
            // ② 整链重试时 confirmOne 会经 findReusableTaskId + hasEffectivePlan 命中幂等复用分支，
            //    跳过重复 confirm 只补 OMS 推进与本方法回写，不会重复建运单/任务（D3 幂等兜底）。
            log.error("[C8] 运输任务[{}]计划信息回写失败（itxinfei-logistics-work 不可用），转人工核查", taskId);
            throw new XfException("运输任务[" + taskId + "]计划信息回写失败（itxinfei-logistics-work 不可用）");
        }
        log.info("[C8] 运输任务[{}]已分配，计划发车={}, 计划到达={}", taskId, departure, arrival);
    }

    private boolean isFinalTransportTaskStatus(Integer status) {
        return TransportTaskStatus.COMPLETED.getCode().equals(status)
                || TransportTaskStatus.CANCELLED.getCode().equals(status);
    }

    /**
     * 登记异常调度单转人工（best-effort）
     */
    private void registerManual(OrderLineTripsTruckDriverDTO assignment, Long orgId, String reason) {
        if (assignment == null) {
            return;
        }
        boolean hasUsableOrderId = false;
        if (!CollectionUtils.isEmpty(assignment.getCargoItems())) {
            for (LoadCargoItem item : assignment.getCargoItems()) {
                String orderId = item == null ? null : item.getOrderId();
                if (StringUtils.isBlank(orderId)) {
                    continue;
                }
                hasUsableOrderId = true;
                try {
                    scheduleExceptionOrderService.registerExceptionOrder(orderId, orgId, reason);
                } catch (Exception e) {
                    log.error("[C8] 登记异常调度订单失败: orderId={}", orderId, e);
                }
            }
        }
        // 货量项缺失或 orderId 全为空：退到分组订单兜底，避免登记空单号或静默丢弃
        if (!hasUsableOrderId) {
            registerManualFallback(assignment, orgId, reason);
        }
    }

    /**
     * 兜底登记：cargoItems 无可用户单号时退到分组订单，保证任何分配项都不会被静默丢弃
     */
    private void registerManualFallback(OrderLineTripsTruckDriverDTO assignment, Long orgId, String reason) {
        if (assignment == null) {
            return;
        }
        if (CollectionUtils.isEmpty(assignment.getOrders())) {
            log.warn("[C8] 分配项无订单信息，无法登记异常单: line={}, truck={}",
                    assignment.getTransportLineId(),
                    assignment.getTripsTruckDriverDTO() == null ? null
                            : assignment.getTripsTruckDriverDTO().getTruckId());
            return;
        }
        for (OrderClassifyGroupDTO group : assignment.getOrders()) {
            if (group == null || CollectionUtils.isEmpty(group.getOrders())) {
                continue;
            }
            for (String orderId : group.getOrders()) {
                try {
                    scheduleExceptionOrderService.registerExceptionOrder(orderId, orgId, reason);
                } catch (Exception e) {
                    log.error("[C8] 兜底登记异常调度订单失败: orderId={}", orderId, e);
                }
            }
        }
    }

    private Long extractPlanId(Result result) {
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof Map)) {
            return null;
        }
        Object value = ((Map<?, ?>) data).get("id");
        return value instanceof Number ? ((Number) value).longValue() : null;
    }

    private Long extractTaskId(Result result) {
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof Map)) {
            return null;
        }
        Object value = ((Map<?, ?>) data).get("taskId");
        return value instanceof Number ? ((Number) value).longValue() : null;
    }
}
