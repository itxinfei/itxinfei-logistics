package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.webManager.DriverJobQueryDTO;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.DriverJobFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.webManager.WebManagerFeign;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.EnrichContext;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import com.itxinfei.logistics.vo.work.DriverJobVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 司机作业单相关API
 *
 * @author itxinfei（心飞为你飞）
 */
@RestController
@Slf4j
@Tag(name = "司机作业单相关API")
@RequestMapping("driver-job-manager")
public class ManagerDriverJobController {
    @Autowired
    private WebManagerFeign webManagerFeign;
    @Autowired
    private TransportTaskFeign transportTaskFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TransportOrderFeign transportOrderFeign;
    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private DriverJobFeign driverJobFeign;

    @Operation(summary = "获取司机作业单分页数据")
    @PostMapping("/page")
    @SaCheckPermission("driver-job:list")
    public PageResponse<DriverJobVo> findByPage(@RequestBody DriverJobVo vo) {
        DriverJobQueryDTO dto = new DriverJobQueryDTO();
        if (vo != null) {
            dto.setPage(vo.getPage());
            dto.setPageSize(vo.getPageSize());
            if (vo.getDriver() != null) {
                dto.setDriverName(vo.getDriver().getName());
            }
            if (vo.getTaskTransport() != null) {
                dto.setTaskTransportId(vo.getTaskTransport().getId());
            }
            dto.setStatus(vo.getStatus());
            dto.setId(vo.getId());
        }
        PageResponse<DriverJobDTO> dtoPageResponse = webManagerFeign.findDriverJobByPage(dto);
        // 远程调用返回 PageResponse 可能为 null，先判空避免 NPE
        if (dtoPageResponse == null) {
            return PageResponse.<DriverJobVo>builder().items(new ArrayList<>()).pagesize(vo.getPageSize()).page(vo.getPage()).counts(0L).pages(0L).build();
        }
        List<DriverJobDTO> dtoList = dtoPageResponse.getItems();
        if (CollectionUtils.isEmpty(dtoList)) {
            return PageResponse.<DriverJobVo>builder().items(new ArrayList<>()).pagesize(vo.getPageSize()).page(vo.getPage()).counts(0L).pages(0L).build();
        }

        // ===== 批量预取，消除三重嵌套 N+1（巡检报告 P0-1）=====
        // 一页内原本逐行（org×2 + user + 嵌套运输任务的 trips/org×2/truck/运单×N(订单+6区划)/司机）
        // 可达约 490 次远程调用；改为整页一次批量预取后压到约 30 次。
        Set<Long> orgIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        List<Long> taskTransportIds = new ArrayList<>();
        for (DriverJobDTO dj : dtoList) {
            ManagerBeanUtil.addIdIfPresent(orgIds, dj.getStartOrgId());
            ManagerBeanUtil.addIdIfPresent(orgIds, dj.getEndOrgId());
            ManagerBeanUtil.addIdIfPresent(userIds, dj.getDriverId());
            ManagerBeanUtil.addIdIfPresent(taskTransportIds, dj.getTaskTransportId());
        }
        Map<Long, OrgDTO> orgMap = ManagerBeanUtil.loadOrgsBatch(orgIds, orgFeign);
        Map<Long, UserDTO> userMap = ManagerBeanUtil.loadUsersBatch(userIds, userFeign);

        // 运输任务无批量端点，逐条取（1 次/行，非 N²），用于收集内部富化所需的 id
        Map<Long, TaskTransportDTO> ttMap = new HashMap<>();
        if (transportTaskFeign != null) {
            for (Long ttId : taskTransportIds) {
                if (ttId == null) {
                    continue;
                }
                TaskTransportDTO tt = transportTaskFeign.findById(ttId);
                if (tt != null) {
                    ttMap.put(ttId, tt);
                }
            }
        }
        Set<Long> tripsIds = new HashSet<>();
        Set<Long> truckIds = new HashSet<>();
        List<Long> transportOrderIds = new ArrayList<>();
        for (TaskTransportDTO tt : ttMap.values()) {
            ManagerBeanUtil.addIdIfPresent(tripsIds, tt.getTripsId());
            ManagerBeanUtil.addIdIfPresent(truckIds, tt.getTruckId());
            if (tt.getTransportOrderIds() != null) {
                transportOrderIds.addAll(tt.getTransportOrderIds());
            }
        }
        Map<Long, TransportOrderDTO> transportOrderMap = ManagerBeanUtil.loadTransportOrdersBatch(transportOrderIds, transportOrderFeign);
        Set<Long> orderIds = new HashSet<>();
        for (TransportOrderDTO to : transportOrderMap.values()) {
            ManagerBeanUtil.addIdIfPresent(orderIds, to.getOrderId());
        }
        Map<String, OrderDTO> orderMap = ManagerBeanUtil.loadOrdersBatch(orderIds, orderFeign);
        Set<Long> areaIds = new HashSet<>();
        for (OrderDTO o : orderMap.values()) {
            ManagerBeanUtil.collectOrderAreaIds(areaIds, o);
        }
        Map<Long, AreaDTO> areaMap = ManagerBeanUtil.loadAreasByIdsBatch(areaIds, areaFeign);
        Map<String, TransportTripsDto> tripsMap = ManagerBeanUtil.loadTripsBatch(tripsIds, transportTripsFeign);
        Map<String, TruckDto> truckMap = ManagerBeanUtil.loadTrucksBatch(truckIds, truckFeign);
        Map<Long, List<SysUserVo>> driversByTaskId = ManagerBeanUtil.parseTaskDriversBatch(taskTransportIds, driverJobFeign, userFeign);

        EnrichContext ctx = EnrichContext.builder(transportTripsFeign, orgFeign, userFeign, truckFeign,
                        transportOrderFeign, orderFeign, areaFeign, driverJobFeign)
                .orgMap(orgMap).userMap(userMap).tripsMap(tripsMap).truckMap(truckMap)
                .transportOrderMap(transportOrderMap).orderMap(orderMap).areaMap(areaMap)
                .driversByTaskId(driversByTaskId).build();

        List<DriverJobVo> voList = dtoList.stream().map(dj -> {
            TaskTransportDTO tt = dj.getTaskTransportId() != null ? ttMap.get(dj.getTaskTransportId()) : null;
            return ManagerBeanUtil.parseDriverJobDTO2Vo(dj, tt, ctx);
        }).collect(Collectors.toList());

        return PageResponse.<DriverJobVo>builder().items(voList).pagesize(vo.getPageSize()).page(vo.getPage()).counts(dtoPageResponse.getCounts()).pages(dtoPageResponse.getPages()).build();
    }

    /**
     * 管理端修正司机作业单（干预场景：司机端卡单/录入纠错）。
     * 状态白名单：仅允许复位「待执行(1)」或「作废(5)」——进行中(2)/改派(3)/已完成(4) 是司机端
     * 真实流转产物，管理端手动伪造会污染结算与绩效；已完成单不可作废。
     */
    @Operation(summary = "修正司机作业单（状态限复位待执行/作废，支持对接人纠错）")
    @PutMapping("/{id}")
    @SaCheckPermission("driver-job:update")
    public Result updateJob(@PathVariable(name = "id") String id, @RequestBody DriverJobVo vo) {
        Long jobId = ManagerBeanUtil.toLongOrNull(id);
        if (jobId == null) {
            return Result.error(400, "作业单 id 非法");
        }
        DriverJobDTO dto = driverJobFeign.findById(jobId);
        if (dto == null || dto.getId() == null) {
            return Result.error(404, "作业单不存在");
        }
        if (vo.getStatus() != null && !vo.getStatus().equals(dto.getStatus())) {
            final int statusPending = 1;
            final int statusCancelled = 5;
            final int statusCompleted = 4;
            if (vo.getStatus() != statusPending && vo.getStatus() != statusCancelled) {
                return Result.error(400, "状态仅允许修正为：待执行/已作废");
            }
            if (vo.getStatus() == statusCancelled && dto.getStatus() != null && dto.getStatus() == statusCompleted) {
                return Result.error(400, "已完成作业单不可作废");
            }
            dto.setStatus(vo.getStatus());
        }
        if (vo.getStartHandover() != null) {
            dto.setStartHandover(vo.getStartHandover());
        }
        if (vo.getFinishHandover() != null) {
            dto.setFinishHandover(vo.getFinishHandover());
        }
        driverJobFeign.updateById(dto.getId(), dto);
        return Result.ok();
    }

}
