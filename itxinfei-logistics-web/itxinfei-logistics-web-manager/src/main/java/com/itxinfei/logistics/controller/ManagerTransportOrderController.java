package com.itxinfei.logistics.controller;
import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.webManager.TransportOrderQueryDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.DriverJobFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.webManager.WebManagerFeign;
import com.itxinfei.logistics.util.EnrichContext;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.work.TaskTransportVo;
import com.itxinfei.logistics.vo.work.TransportOrderVo;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.Objects;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-01-06
 */
@Slf4j
@Tag(name = "运单相关Api")
@RestController
@RequestMapping("transport-order-manager")
public class ManagerTransportOrderController {
    @Autowired
    private TransportOrderFeign transportOrderFeign;
    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private DriverJobFeign driverJobFeign;
    @Autowired
    private TransportTaskFeign transportTaskFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private WebManagerFeign webManagerFeign;

    @Operation(summary = "获取运单分页数据")
    @PostMapping("/page")
    @SaCheckPermission("transport:list")
    public PageResponse<TransportOrderVo> findByPage(@RequestBody TransportOrderVo vo) {
        // 分页口径统一走 PageQuery：vo 可空、page/pageSize 为空/非法/超大都会被收敛，回显同样用归一化值
        Integer reqPage = vo == null ? null : vo.getPage();
        Integer reqSize = vo == null ? null : vo.getPageSize();
        int page = PageQuery.normalizePage(reqPage, reqSize);
        int pageSize = PageQuery.normalizeSize(reqPage, reqSize);
        TransportOrderQueryDTO dto = new TransportOrderQueryDTO();
        if (vo != null) {
            dto.setPage(page);
            dto.setPageSize(pageSize);
            dto.setStatus(vo.getStatus());
            dto.setSchedulingStatus(vo.getSchedulingStatus());
            dto.setStatusList(vo.getStatusList());
            dto.setId(vo.getId());
            if (vo.getOrder() != null) {
                dto.setSenderName(vo.getOrder().getSenderName());
                dto.setSenderPhone(vo.getOrder().getSenderPhone());
                if (vo.getOrder().getSenderProvince() != null) {
                    dto.setSenderProvinceId(vo.getOrder().getSenderProvince().getId());
                }
                if (vo.getOrder().getSenderCity() != null) {
                    dto.setSenderCityId(vo.getOrder().getSenderCity().getId());
                }
                if (vo.getOrder().getSenderCounty() != null) {
                    dto.setSenderCountyId(vo.getOrder().getSenderCounty().getId());
                }
                dto.setReceiverName(vo.getOrder().getReceiverName());
                dto.setReceiverPhone(vo.getOrder().getReceiverPhone());
                if (vo.getOrder().getReceiverProvince() != null) {
                    dto.setReceiverProvinceId(vo.getOrder().getReceiverProvince().getId());
                }
                if (vo.getOrder().getReceiverCity() != null) {
                    dto.setReceiverCityId(vo.getOrder().getReceiverCity().getId());
                }
                if (vo.getOrder().getReceiverCounty() != null) {
                    dto.setReceiverCountyId(vo.getOrder().getReceiverCounty().getId());
                }
            }
        }
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        PageResponse<TransportOrderDTO> dtoPageResponse = webManagerFeign.findTransportOrderByPage(dto);
        List<TransportOrderDTO> dtoList = ManagerRx.items(dtoPageResponse);
        // 批量预取，消除分页 N+1：整页一次取订单 + 一次取区划（原实现逐行 1 次订单 + 最多 6 次区划）
        Set<Long> orderIds = new HashSet<>();
        for (TransportOrderDTO to : dtoList) {
            ManagerBeanUtil.addIdIfPresent(orderIds, to.getOrderId());
        }
        Map<String, OrderDTO> orderMap = ManagerBeanUtil.loadOrdersBatch(orderIds, orderFeign);
        Set<Long> areaIds = new HashSet<>();
        for (OrderDTO o : orderMap.values()) {
            ManagerBeanUtil.collectOrderAreaIds(areaIds, o);
        }
        Map<Long, AreaDTO> areaMap = ManagerBeanUtil.loadAreasByIdsBatch(areaIds, areaFeign);
        EnrichContext ctx = EnrichContext.builder(transportTripsFeign, orgFeign, userFeign, truckFeign,
                        transportOrderFeign, orderFeign, areaFeign, driverJobFeign)
                .orderMap(orderMap).areaMap(areaMap).build();
        List<TransportOrderVo> voList = dtoList.stream()
                .map(transportOrderDTO -> ManagerBeanUtil.parseTransportOrderDTO2Vo(transportOrderDTO, ctx))
                .collect(Collectors.toList());
        return PageResponse.<TransportOrderVo>builder().items(voList).pagesize(pageSize).page(page)
                .counts(dtoPageResponse != null ? dtoPageResponse.getCounts() : 0L)
                .pages(dtoPageResponse != null ? dtoPageResponse.getPages() : 0L).build();
    }

    @Operation(summary = "获取运单详情")
    @GetMapping("/{id}")
    @SaCheckPermission("transport:detail")
    public TransportOrderVo findById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long transportOrderId = IdUtils.parseOrNull(id);
        if (transportOrderId == null) {
            throw new XfException("运单ID不合法", 400);
        }
        // 远程查询可能返回 null，先判空避免后续转换 NPE
        TransportOrderDTO dto = transportOrderFeign.findById(transportOrderId);
        if (dto == null) {
            TransportOrderVo empty = new TransportOrderVo();
            empty.setId(id);
            return empty;
        }
        TransportOrderVo vo = ManagerBeanUtil.parseTransportOrderDTO2Vo(dto, orderFeign, areaFeign);
        if (vo.getOrder() != null && StringUtils.isNotEmpty(vo.getOrder().getId())) {
            // 内部串统一走 IdUtils：解析失败跳过关联查询，不再抛 NFE 落 500
            Long relOrderId = IdUtils.parseOrNull(vo.getOrder().getId());
            if (relOrderId != null) {
                //查询取派件任务信息
                TaskPickupDispatchDTO taskPickupDispatchQueryDTO = new TaskPickupDispatchDTO();
                taskPickupDispatchQueryDTO.setOrderId(relOrderId);
                List<TaskPickupDispatchDTO> taskPickupDispatchDTOList = pickupDispatchTaskFeign.findAll(taskPickupDispatchQueryDTO);
                if (taskPickupDispatchDTOList != null && taskPickupDispatchDTOList.size() > 0) {
                    taskPickupDispatchDTOList.forEach(taskPickupDispatchDTO -> {
                        if (String.valueOf(taskPickupDispatchDTO.getOrderId()).equals(vo.getOrder().getId()) && taskPickupDispatchDTO.getTaskType() == PickupDispatchTaskType.PICKUP.getCode()) {
                            //取件信息
                            vo.setTaskPickup(ManagerBeanUtil.parseTaskPickupDispatchDTO2Vo(taskPickupDispatchDTO, orderFeign, areaFeign, orgFeign, userFeign));
                        }
                        if (String.valueOf(taskPickupDispatchDTO.getOrderId()).equals(vo.getOrder().getId()) && taskPickupDispatchDTO.getTaskType() == PickupDispatchTaskType.DISPATCH.getCode()) {
                            //派件信息
                            vo.setTaskDispatch(ManagerBeanUtil.parseTaskPickupDispatchDTO2Vo(taskPickupDispatchDTO, orderFeign, areaFeign, orgFeign, userFeign));
                        }
                    });
                }
            }
        }
        //获取运输信息
        List<TaskTransportVo> taskTransportVoList = new ArrayList<>();
        // 内部串统一走 IdUtils：解析失败按空列表处理，不抛 NFE
        Long queryId = IdUtils.parseOrNull(vo.getId());
        List<TaskTransportDTO> taskTransportDTOList = queryId == null ? null : transportTaskFeign.findAllByOrderIdOrTaskId(queryId, null);
        if (taskTransportDTOList != null) {
            // 与运输任务分页同一口径：司机信息批量预置，避免逐个任务远程查（昨天只改了分页，此处遗漏）
            Map<Long, List<SysUserVo>> driversByTaskId = ManagerBeanUtil.parseTaskDriversBatch(
                    taskTransportDTOList.stream().map(TaskTransportDTO::getId).filter(Objects::nonNull)
                            .collect(Collectors.toList()),
                    driverJobFeign, userFeign);
            taskTransportDTOList.forEach(taskTransportDTO -> taskTransportVoList.add(ManagerBeanUtil.parseTaskTransportDTO2Vo(taskTransportDTO, transportTripsFeign, orgFeign, userFeign, truckFeign, transportOrderFeign, orderFeign, areaFeign, driverJobFeign, driversByTaskId)));
        }
        vo.setTaskTransports(taskTransportVoList);
        return vo;
    }
}
