package com.itxinfei.logistics.controller;
import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.webManager.TaskTransportQueryDTO;
import com.itxinfei.logistics.DTO.webManager.TransportBoardDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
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
import com.itxinfei.logistics.util.EnrichContext;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.work.PointDTO;
import com.itxinfei.logistics.vo.work.TaskTransportVo;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.Objects;


/**
 * <p>
 * 运输任务表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-29
 */
@Slf4j
@RestController
@Tag(name = "运输任务API")
@RequestMapping("transport-task-manager")
public class ManagerTransportTaskController {
    @Autowired
    private TransportTaskFeign transportTaskFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private DriverJobFeign driverJobFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TransportOrderFeign transportOrderFeign;
    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private WebManagerFeign webManagerFeign;

    @Operation(summary = "获取运输任务分页数据")
    @PostMapping("/page")
    @SaCheckPermission("task:list")
    public PageResponse<TaskTransportVo> findByPage(@RequestBody TaskTransportVo vo) {
        TaskTransportQueryDTO dto = new TaskTransportQueryDTO();
        if (vo != null) {
            dto.setPage(vo.getPage());
            dto.setPageSize(vo.getPageSize());
            dto.setStatus(vo.getStatus());
            dto.setId(vo.getId());
            dto.setDriverName(vo.getDriverName());
        }
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        PageResponse<TaskTransportDTO> dtoPageResponse = webManagerFeign.findTaskTransportByPage(dto);
        List<TaskTransportDTO> dtoList = ManagerRx.items(dtoPageResponse);
        // 批量预取，消除分页嵌套 N+1：整页几次批量查询替代「每任务 车次+机构×2+车辆+运单×N(订单+区划)+司机」
        Set<Long> tripsIds = new HashSet<>();
        Set<Long> startOrgIds = new HashSet<>();
        Set<Long> endOrgIds = new HashSet<>();
        Set<Long> truckIds = new HashSet<>();
        List<Long> transportOrderIds = new java.util.ArrayList<>();
        for (TaskTransportDTO tt : dtoList) {
            ManagerBeanUtil.addIdIfPresent(tripsIds, tt.getTripsId());
            ManagerBeanUtil.addIdIfPresent(startOrgIds, tt.getStartOrgId());
            ManagerBeanUtil.addIdIfPresent(endOrgIds, tt.getEndOrgId());
            ManagerBeanUtil.addIdIfPresent(truckIds, tt.getTruckId());
            if (tt.getTransportOrderIds() != null) {
                transportOrderIds.addAll(tt.getTransportOrderIds());
            }
        }
        Set<Long> orgIds = new HashSet<>();
        orgIds.addAll(startOrgIds);
        orgIds.addAll(endOrgIds);
        Map<Long, OrgDTO> orgMap = ManagerBeanUtil.loadOrgsBatch(orgIds, orgFeign);
        Map<String, TransportTripsDto> tripsMap = ManagerBeanUtil.loadTripsBatch(tripsIds, transportTripsFeign);
        Map<String, TruckDto> truckMap = ManagerBeanUtil.loadTrucksBatch(truckIds, truckFeign);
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
        // 司机信息：一页任务一次 driver-job 查询 + 一次用户查询
        Map<Long, List<SysUserVo>> driversByTaskId = ManagerBeanUtil.parseTaskDriversBatch(
                dtoList.stream().map(TaskTransportDTO::getId).filter(Objects::nonNull).collect(Collectors.toList()),
                driverJobFeign, userFeign);
        EnrichContext ctx = EnrichContext.builder(transportTripsFeign, orgFeign, userFeign, truckFeign,
                        transportOrderFeign, orderFeign, areaFeign, driverJobFeign)
                .orgMap(orgMap).tripsMap(tripsMap).truckMap(truckMap)
                .transportOrderMap(transportOrderMap).orderMap(orderMap).areaMap(areaMap)
                .driversByTaskId(driversByTaskId).build();
        List<TaskTransportVo> voList = dtoList.stream()
                .map(taskTransportDTO -> ManagerBeanUtil.parseTaskTransportDTO2Vo(taskTransportDTO, ctx))
                .collect(Collectors.toList());
        return PageResponse.<TaskTransportVo>builder().items(voList).pagesize(vo.getPageSize()).page(vo.getPage())
                .counts(dtoPageResponse != null ? dtoPageResponse.getCounts() : 0L)
                .pages(dtoPageResponse != null ? dtoPageResponse.getPages() : 0L).build();
    }

    @Operation(summary = "获取运输任务详情")
    @GetMapping("/{id}")
    @SaCheckPermission("task:detail")
    public TaskTransportVo findById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long taskId = IdUtils.parseOrNull(id);
        if (taskId == null) {
            throw new XfException("任务ID不合法", 400);
        }
        TaskTransportDTO dto = transportTaskFeign.findById(taskId);
        TaskTransportVo vo;
        // 说明：任务实时轨迹已由 GPS 模块提供（itxinfei-logistics-netty /trace/replay），此处返回任务基础信息
        if (dto != null) {
            vo = ManagerBeanUtil.parseTaskTransportDTO2Vo(dto, transportTripsFeign, orgFeign, userFeign, truckFeign, transportOrderFeign, orderFeign, areaFeign, driverJobFeign);
        } else {
            vo = new TaskTransportVo();
            vo.setId(id);
        }
        return vo;
    }

    @Operation(summary = "获取运输任务坐标")
    @GetMapping("point/{id}")
    @SaCheckPermission("task:detail")
    public LinkedHashSet<PointDTO> findPointById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long taskId = IdUtils.parseOrNull(id);
        if (taskId == null) {
            throw new XfException("任务ID不合法", 400);
        }
        LinkedHashSet<PointDTO> pointDTOS = new LinkedHashSet<>();
        TaskTransportDTO dto = transportTaskFeign.findById(taskId);
        if (dto == null) {
            return pointDTOS;
        }
        // 远程调用直接返回 OrgDTO，可能为 null，判空避免 NPE
        OrgDTO startOrg = orgFeign.get(dto.getStartOrgId());
        OrgDTO endOrg = orgFeign.get(dto.getEndOrgId());
        if (startOrg == null || endOrg == null) {
            return pointDTOS;
        }
        PointDTO pointDTO1 = new PointDTO();
        pointDTO1.setName(startOrg.getName());
        pointDTO1.setMarkerPoints(startOrg.getLongitude(), startOrg.getLatitude());
        pointDTOS.add(pointDTO1);
        PointDTO pointDTO2 = new PointDTO();
        pointDTO2.setName(endOrg.getName());
        pointDTO2.setMarkerPoints(endOrg.getLongitude(), endOrg.getLatitude());
        pointDTOS.add(pointDTO2);
        return pointDTOS;
    }

    @Operation(summary = "运输闭环看板聚合数据（DSP-01：六阶段计数+任务/运单状态分布）")
    @GetMapping("/board")
    @SaCheckPermission("task:list")
    public TransportBoardDTO board() {
        // 远程调用可能返回 null，统一空对象防御，前端按空数据处理
        TransportBoardDTO board = webManagerFeign.findTransportBoard();
        return board != null ? board : new TransportBoardDTO();
    }

    @Operation(summary = "更新运输任务")
    @PutMapping("/{id}")
    @SaCheckPermission("task:update")
    public Object update(@PathVariable(name = "id") String id, @RequestBody TaskTransportVo vo) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long taskId = IdUtils.parseOrNull(id);
        if (taskId == null) {
            throw new XfException("任务ID不合法", 400);
        }
        TaskTransportDTO dto = transportTaskFeign.updateById(taskId, ManagerBeanUtil.parseTaskTransportVo2DTO(vo));
        // work 下游校验失败时返回 {"code":500,"msg":"...","data":null}，而 Feign 声明裸 DTO，
        // Jackson 把 code/msg/data 全部忽略后得到「全字段 null 对象」；若不判空，会被 GlobalResponseAdvice
        // 包成 code=0 success 对外谎报成功（实测踩中）。此处显式透出失败。
        if (dto == null || dto.getId() == null) {
            log.error("运输任务更新失败，work 未返回有效数据：id={}", id);
            return Result.error(500, "运输任务更新失败，请稍后重试");
        }
        return ManagerBeanUtil.parseTaskTransportDTO2Vo(dto, transportTripsFeign, orgFeign, userFeign, truckFeign, transportOrderFeign, orderFeign, areaFeign, driverJobFeign);
    }
}
