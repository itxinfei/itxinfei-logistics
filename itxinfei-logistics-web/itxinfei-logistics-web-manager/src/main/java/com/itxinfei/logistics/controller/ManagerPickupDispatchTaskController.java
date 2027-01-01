package com.itxinfei.logistics.controller;
import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.webManager.TaskPickupDispatchQueryDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.webManager.WebManagerFeign;
import com.itxinfei.logistics.util.EnrichContext;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.work.TaskPickupDispatchVo;
import com.itxinfei.logistics.vo.work.VillageBatchAssignResultVo;
import com.itxinfei.logistics.vo.work.VillageBatchAssignVo;
import com.itxinfei.logistics.vo.work.VillagePendingOrderQueryVo;
import com.itxinfei.logistics.vo.work.VillagePendingOrderVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 取件、派件任务信息表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-29
 */
@Tag(name = "派件、取件任务相关API")
@Slf4j
@RestController
@RequestMapping("pickup-dispatch-task-manager")
public class ManagerPickupDispatchTaskController {
    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private WebManagerFeign webManagerFeign;

    @Operation(summary = "获取取派件分页数据")
    @PostMapping("/page")
    @SaCheckPermission("pickup:list")
    public PageResponse<TaskPickupDispatchVo> findByPage(@RequestBody TaskPickupDispatchVo vo) {
        TaskPickupDispatchQueryDTO dto = new TaskPickupDispatchQueryDTO();
        if (vo != null) {
            dto.setPage(vo.getPage());
            dto.setPageSize(vo.getPageSize());
            if (vo.getTransportOrder() != null) {
                dto.setTransportOrderId(vo.getTransportOrder().getId());
            }
            if (vo.getCourier() != null) {
                dto.setCourierName(vo.getCourier().getName());
            }
            dto.setTaskType(vo.getTaskType());
            dto.setStatus(vo.getStatus());
            if (vo.getOrder() != null) {
                dto.setSenderName(vo.getOrder().getSenderName());
                if (vo.getOrder().getSenderProvince() != null) {
                    dto.setSenderProvinceId(vo.getOrder().getSenderProvince().getId());
                }
                if (vo.getOrder().getSenderCity() != null) {
                    dto.setSenderCityId(vo.getOrder().getSenderCity().getId());
                }
                dto.setReceiverName(vo.getOrder().getReceiverName());
                if (vo.getOrder().getReceiverProvince() != null) {
                    dto.setReceiverProvinceId(vo.getOrder().getReceiverProvince().getId());
                }
                if (vo.getOrder().getReceiverCity() != null) {
                    dto.setReceiverCityId(vo.getOrder().getReceiverCity().getId());
                }
            }
        }
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        PageResponse<TaskPickupDispatchDTO> dtoPageResponse = webManagerFeign.findTaskPickupDispatchJobByPage(dto);
        List<TaskPickupDispatchDTO> dtoList = ManagerRx.items(dtoPageResponse);
        // 批量预取，消除分页 N+1：整页一次取订单 + 区划 + 机构 + 快递员（原实现逐行各查一次）
        Set<Long> orderIds = new HashSet<>();
        Set<Long> orgIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (TaskPickupDispatchDTO task : dtoList) {
            ManagerBeanUtil.addIdIfPresent(orderIds, task.getOrderId());
            ManagerBeanUtil.addIdIfPresent(orgIds, task.getOrgId());
            ManagerBeanUtil.addIdIfPresent(userIds, task.getCourierId());
        }
        Map<String, OrderDTO> orderMap = ManagerBeanUtil.loadOrdersBatch(orderIds, orderFeign);
        Set<Long> areaIds = new HashSet<>();
        for (OrderDTO o : orderMap.values()) {
            ManagerBeanUtil.collectOrderAreaIds(areaIds, o);
        }
        Map<Long, AreaDTO> areaMap = ManagerBeanUtil.loadAreasByIdsBatch(areaIds, areaFeign);
        Map<Long, OrgDTO> orgMap = ManagerBeanUtil.loadOrgsBatch(orgIds, orgFeign);
        Map<Long, UserDTO> userMap = ManagerBeanUtil.loadUsersBatch(userIds, userFeign);
        EnrichContext ctx = EnrichContext.builder(null, orgFeign, userFeign, null,
                        null, orderFeign, areaFeign, null)
                .orderMap(orderMap).areaMap(areaMap).orgMap(orgMap).userMap(userMap).build();
        List<TaskPickupDispatchVo> voList = dtoList.stream()
                .map(taskPickupDispatchDTO -> ManagerBeanUtil.parseTaskPickupDispatchDTO2Vo(taskPickupDispatchDTO, ctx))
                .collect(Collectors.toList());
        return PageResponse.<TaskPickupDispatchVo>builder().items(voList).pagesize(vo != null && vo.getPageSize() != null ? vo.getPageSize() : 10).page(vo != null && vo.getPage() != null ? vo.getPage() : 1)
                .counts(dtoPageResponse != null ? dtoPageResponse.getCounts() : 0L)
                .pages(dtoPageResponse != null ? dtoPageResponse.getPages() : 0L).build();
    }

    @Operation(summary = "更新取派件任务")
    @PutMapping("/{id}")
    @SaCheckPermission("pickup:update")
    public TaskPickupDispatchVo update(@PathVariable(name = "id") String id, @RequestBody TaskPickupDispatchVo vo) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long taskId = IdUtils.parseOrNull(id);
        if (taskId == null) {
            throw new XfException("任务ID不合法", 400);
        }
        TaskPickupDispatchDTO dto = pickupDispatchTaskFeign.updateById(taskId, ManagerBeanUtil.parseTaskPickupDispatchVo2DTO(vo));
        return ManagerBeanUtil.parseTaskPickupDispatchDTO2Vo(dto, orderFeign, areaFeign, orgFeign, userFeign);
    }

    // ===== VLG-04：按村批量派单 =====

    /**
     * 按村查询待派订单（VLG-04）
     *
     * @param vo 查询条件（村 + 状态集合，分页）
     * @return 待派订单分页（含是否已有派件任务标记）
     */
    @Operation(summary = "按村查询待派订单")
    @PostMapping("/pending-by-village")
    @SaCheckPermission("pickup:list")
    public PageResponse<VillagePendingOrderVo> pendingByVillage(@RequestBody VillagePendingOrderQueryVo vo) {
        if (vo.getReceiverVillageId() == null || vo.getReceiverVillageId().isEmpty()) {
            throw new XfException("请选择村庄", 400);
        }
        int page = vo.getPage() == null || vo.getPage() < 1 ? 1 : vo.getPage();
        int pageSize = vo.getPageSize() == null || vo.getPageSize() < 1 ? 20 : vo.getPageSize();
        OrderDTO query = new OrderDTO();
        query.setReceiverVillageId(vo.getReceiverVillageId());
        query.setStatusList(vo.getStatusList());
        query.setPage(page);
        query.setPageSize(pageSize);
        PageResponse<OrderDTO> orderPage = orderFeign.findByPage(query);
        List<OrderDTO> orders = ManagerRx.items(orderPage);

        // 已有派件任务的订单：标记并禁止重复派（口径：taskType=2，不限状态）
        Set<Long> dispatchedOrderIds = new HashSet<>();
        List<Long> orderIds = orders.stream()
                .map(o -> parseOrderId(o.getId()))
                .filter(id -> id != null)
                .collect(Collectors.toList());
        if (!orderIds.isEmpty()) {
            TaskPickupDispatchDTO taskQuery = new TaskPickupDispatchDTO();
            taskQuery.setOrderIds(orderIds);
            taskQuery.setTaskType(PickupDispatchTaskType.DISPATCH.getCode());
            List<TaskPickupDispatchDTO> tasks = pickupDispatchTaskFeign.findAll(taskQuery);
            if (tasks != null) {
                dispatchedOrderIds = tasks.stream()
                        .map(TaskPickupDispatchDTO::getOrderId)
                        .filter(id -> id != null)
                        .collect(Collectors.toSet());
            }
        }

        List<VillagePendingOrderVo> voList = new java.util.ArrayList<>();
        for (OrderDTO o : orders) {
            VillagePendingOrderVo row = new VillagePendingOrderVo();
            row.setId(o.getId());
            row.setReceiverName(o.getReceiverName());
            row.setReceiverPhone(o.getReceiverPhone());
            row.setReceiverAddress(o.getReceiverAddress());
            row.setReceiverVillageId(o.getReceiverVillageId());
            row.setStatus(o.getStatus());
            row.setDeliveryMode(o.getDeliveryMode());
            row.setPickupArriveTime(o.getPickupArriveTime());
            row.setCreateTime(o.getCreateTime());
            Long oid = parseOrderId(o.getId());
            row.setHasDispatchTask(oid != null && dispatchedOrderIds.contains(oid));
            voList.add(row);
        }
        return PageResponse.<VillagePendingOrderVo>builder()
                .items(voList).pagesize(pageSize).page(page)
                .counts(orderPage != null ? orderPage.getCounts() : 0L)
                .pages(orderPage != null ? orderPage.getPages() : 0L)
                .build();
    }

    /**
     * 按村批量指派（VLG-04）：循环复用既有建任务/指派接口，逐单收集失败明细不回滚。
     *
     * @param vo 快递员 + 订单 id 列表（任务承接机构由订单收件村所属自提点自动推导）
     * @return 成功数与失败明细
     */
    @Operation(summary = "按村批量指派")
    @PostMapping("/batch-assign")
    @SaCheckPermission("pickup:update")
    public VillageBatchAssignResultVo batchAssign(@RequestBody VillageBatchAssignVo vo) {
        if (vo.getCourierId() == null) {
            throw new XfException("请选择快递员", 400);
        }
        if (vo.getOrderIds() == null || vo.getOrderIds().isEmpty()) {
            throw new XfException("请勾选订单", 400);
        }
        List<String> failures = new java.util.ArrayList<>();
        int successCount = 0;
        // 快递员存在性校验前置：work 端只判空不验存在，避免幽灵 courier_id 落库
        UserDTO courier = userFeign.get(vo.getCourierId());
        if (courier == null || courier.getId() == null) {
            throw new XfException("快递员不存在", 400);
        }
        // 任务承接机构口径：订单收件村所属自提点（org_type=5），同村只查一次；查不到的村记入 miss 避免重复远程调用
        Map<Long, Long> villageOrgCache = new HashMap<>();
        Set<Long> villageOrgMiss = new HashSet<>();
        // 纵深防御：前端可选性之外，后端同样跳过已存在派件任务的订单
        Set<Long> dispatchedOrderIds = new HashSet<>();
        TaskPickupDispatchDTO existQuery = new TaskPickupDispatchDTO();
        existQuery.setOrderIds(vo.getOrderIds());
        existQuery.setTaskType(PickupDispatchTaskType.DISPATCH.getCode());
        List<TaskPickupDispatchDTO> existTasks = pickupDispatchTaskFeign.findAll(existQuery);
        if (existTasks != null) {
            dispatchedOrderIds = existTasks.stream()
                    .map(TaskPickupDispatchDTO::getOrderId)
                    .filter(id -> id != null)
                    .collect(Collectors.toSet());
        }
        // 批内去重：防重清单是循环前查一次，同批重复 id 会双写；数据库 uk_order_task_type 唯一键兼底并发
        Set<Long> seenOrderIds = new HashSet<>();
        for (Long orderId : vo.getOrderIds()) {
            try {
                if (orderId == null) {
                    failures.add("(空): 订单 id 为空");
                    continue;
                }
                if (!seenOrderIds.add(orderId)) {
                    failures.add(orderId + ": 同一批次重复订单，已去重跳过");
                    continue;
                }
                if (dispatchedOrderIds.contains(orderId)) {
                    failures.add(orderId + ": 已存在派件任务，跳过");
                    continue;
                }
                OrderDTO order = orderFeign.findById(String.valueOf(orderId));
                if (order == null || order.getId() == null) {
                    failures.add(orderId + ": 订单不存在");
                    continue;
                }
                // 机构归属：按收件村查自提点；村庄缺失/非法或村下无自提点均视为无法派单
                Long villageId = parseOrderId(order.getReceiverVillageId());
                if (villageId == null) {
                    failures.add(orderId + ": 订单未关联村庄，无法确定所属自提点");
                    continue;
                }
                Long orgId;
                if (villageOrgMiss.contains(villageId)) {
                    orgId = null;
                } else {
                    orgId = villageOrgCache.get(villageId);
                    if (orgId == null && !villageOrgCache.containsKey(villageId)) {
                        List<OrgDTO> orgs = orgFeign.listByVillage(OrgType.PICKUP_POINT.getType(), villageId);
                        if (orgs != null && !orgs.isEmpty()) {
                            orgId = orgs.get(0).getId();
                            villageOrgCache.put(villageId, orgId);
                        } else {
                            villageOrgMiss.add(villageId);
                        }
                    }
                }
                if (orgId == null) {
                    failures.add(orderId + ": 未找到该村所属自提点，无法派单");
                    continue;
                }
                TaskPickupDispatchDTO saveDto = new TaskPickupDispatchDTO();
                saveDto.setOrderId(orderId);
                saveDto.setTaskType(PickupDispatchTaskType.DISPATCH.getCode());
                saveDto.setCourierId(vo.getCourierId());
                saveDto.setOrgId(orgId);
                TaskPickupDispatchDTO saved = pickupDispatchTaskFeign.save(saveDto);
                if (saved == null || saved.getId() == null) {
                    failures.add(orderId + ": 建派件任务失败");
                    continue;
                }
                // 与单条指派同路径：PUT courierId 非空时置为已分配
                TaskPickupDispatchDTO assignDto = new TaskPickupDispatchDTO();
                assignDto.setId(saved.getId());
                assignDto.setCourierId(vo.getCourierId());
                TaskPickupDispatchDTO updated = pickupDispatchTaskFeign.updateById(saved.getId(), assignDto);
                if (updated == null || updated.getId() == null) {
                    failures.add(orderId + ": 任务已建但指派失败");
                    continue;
                }
                successCount++;
            } catch (Exception e) {
                log.warn("按村批量指派失败 orderId={}", orderId, e);
                failures.add(orderId + ": 建派件任务失败");
            }
        }
        return new VillageBatchAssignResultVo(successCount, failures);
    }

    /**
     * 取派任务自动派兜底（DIS-01 / D-43）：扫描超时未分配任务，按同网点负载选人指派；
     * 无候选人转「待人工分配」，不硬派。定时兜底默认关闭，此端点用于人工触发。
     *
     * @param limit 本轮处理上限（不传默认 200）
     * @return 本轮兜底结果统计（扫描/指派/转待人工/冲突/异常）
     */
    @Operation(summary = "取派任务自动派兜底")
    @PostMapping("/auto-assign")
    @SaCheckPermission("pickup:update")
    public AutoDispatchResultDTO autoAssign(
            @RequestParam(value = "limit", required = false, defaultValue = "200") Integer limit) {
        log.info("手动触发取派任务自动派兜底, limit={}", limit);
        return pickupDispatchTaskFeign.autoAssign(limit);
    }

    /** 订单 id 字符串转 Long（雪花 id 为纯数字；异常数据返回 null 由调用方降级），统一走 IdUtils */
    private Long parseOrderId(String id) {
        Long orderId = IdUtils.parseOrNull(id);
        if (orderId == null && id != null && !id.isBlank()) {
            log.warn("非法订单 id: {}", id);
        }
        return orderId;
    }
}
