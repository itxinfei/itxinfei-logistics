package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.*;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.entity.*;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.future.XfCompletableFuture;
import com.itxinfei.logistics.service.*;
import com.itxinfei.logistics.utils.IdConvert;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 定时任务日志
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@RestController
@RequestMapping("/scheduleLog")
@Tag(name = "定时任务日志")
public class ScheduleJobLogController {
    @Autowired
    private IScheduleJobLogService scheduleJobLogService;
    @Autowired
    private IScheduleJobService scheduleJobService;

    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private IOrderClassifyService orderClassifyService;
    @Autowired
    private IOrderClassifyAttachService orderClassifyAttachService;
    @Autowired
    private ICacheLineUseService cacheLineUseService;
    @Autowired
    private ICacheLineService cacheLineService;
    @Autowired
    private ICacheLineDetailService cacheLineDetailService;

    @Autowired
    private TransportLineFeign transportLineFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private TruckFeign truckFeign;


    @GetMapping("page")
    @Operation(summary = "分页")
    public PageResponse<ScheduleJobLogDTO> page(@Parameter(hidden = true) @RequestParam Map<String, Object> params) {
        if (!params.containsKey("page")) {
            params.put("page", 1);
        }
        if (!params.containsKey("pageSize")) {
            params.put("pageSize", 10);
        }
        if (!params.containsKey("jobId")) {
            Object orgIdObj = params.get("orgId");
            if (orgIdObj == null) {
                //修改点：PageResponse 为纯数据载体，无 error 方法，统一以 XfException 表达参数错误
                throw new XfException("缺少 orgId 参数");
            }
            Long orgId = IdConvert.toLong(orgIdObj.toString());
            if (orgId == null) {
                throw new XfException("orgId 参数非法");
            }
            ScheduleJobDTO scheduleJobDto = scheduleJobService.getByOrgId(orgId);
            if (scheduleJobDto == null) {
                // 该机构尚未配置调度任务（新环境/未开调度）：返回空页而不是 500，
                // 管理端「调度执行记录」在未配置机构应显示空列表，而非整页报错。
                return PageResponse.<ScheduleJobLogDTO>builder()
                        .page(Integer.valueOf(String.valueOf(params.get("page"))))
                        .pagesize(Integer.valueOf(String.valueOf(params.get("pageSize"))))
                        .pages(0L)
                        .counts(0L)
                        .items(List.of())
                        .build();
            }
            params.put("jobId", scheduleJobDto.getId());
        }

        IPage<ScheduleJobLogEntity> page = scheduleJobLogService.page(params);

        List<ScheduleJobLogDTO> newItems = page.getRecords().stream().map(item -> {
            ScheduleJobLogDTO scheduleJobLogDTO = new ScheduleJobLogDTO();
            BeanUtils.copyProperties(item, scheduleJobLogDTO);
            return scheduleJobLogDTO;
        }).collect(Collectors.toList());

        return PageResponse.<ScheduleJobLogDTO>builder()
                .page(Integer.valueOf(String.valueOf(page.getCurrent())))
                .pagesize(Integer.valueOf(String.valueOf(page.getSize())))
                .pages(page.getPages())
                .counts(page.getTotal())
                .items(newItems)
                .build();
    }

    @SneakyThrows
    @GetMapping("{id}")
    @Operation(summary = "信息")
    public ScheduleJobLogDTO info(@PathVariable("id") Long id) {
        ScheduleJobLogDTO logDto = scheduleJobLogService.get(id);
        if (logDto == null) {
            return null;
        }
        // 组合 订单分组等信息
        List<OrderClassifyEntity> orderClassifyEntities = orderClassifyService.findByJobLogId(logDto.getId());
        Set<Long> agencySet = new HashSet<>();
        agencySet.addAll(orderClassifyEntities.stream().map(OrderClassifyEntity::getStartOrgId).filter(Objects::nonNull).collect(Collectors.toSet()));
        agencySet.addAll(orderClassifyEntities.stream().map(OrderClassifyEntity::getEndOrgId).filter(Objects::nonNull).collect(Collectors.toSet()));

        CompletableFuture<Map<Long, OrgDTO>> agnecyMapFuture = XfCompletableFuture.agencyMapFuture(orgFeign, null, agencySet, null);
        Map<Long, OrgDTO> agencyMap = agnecyMapFuture.get();

        List<OrderClassifyLogDTO> orderClassifyLogDTOS = orderClassifyEntities.stream().map(item -> {
            OrderClassifyLogDTO orderClassifyLogDTO = new OrderClassifyLogDTO();
            BeanUtils.copyProperties(item, orderClassifyLogDTO);
            if (orderClassifyLogDTO.getStartOrgId() != null) {
                OrgDTO startAgency = agencyMap.get(orderClassifyLogDTO.getStartOrgId());
                if (startAgency != null) {
                    orderClassifyLogDTO.setStartAgency(startAgency.getName());
                }
            }
            if (orderClassifyLogDTO.getEndOrgId() != null) {
                OrgDTO endAgency = agencyMap.get(orderClassifyLogDTO.getEndOrgId());
                if (endAgency != null) {
                    orderClassifyLogDTO.setEndAgency(endAgency.getName());
                }
            }

            buildTransportLine(item, orderClassifyLogDTO);

            buildTripsTruckDriver(item, orderClassifyLogDTO);

            return orderClassifyLogDTO;
        }).collect(Collectors.toList());

        logDto.setOrderClassifyLogDTOS(orderClassifyLogDTOS);
        return logDto;
    }

    /**
     * 获取当前使用的车次 车辆 司机信息
     *
     * @param item
     * @param orderClassifyLogDTO
     */
    @SneakyThrows
    private void buildTripsTruckDriver(OrderClassifyEntity item, OrderClassifyLogDTO orderClassifyLogDTO) {
        LambdaQueryWrapper<OrderClassifyAttachEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(OrderClassifyAttachEntity::getClassifyId, item.getId());
        wrapper.orderByAsc(OrderClassifyAttachEntity::getCreateTime);
        List<OrderClassifyAttachEntity> orderClassifyAttachs = orderClassifyAttachService.list(wrapper);

        // 车次/车辆为 itxinfei-logistics-base String 边界，转 String 集合后远程查询；司机内部即 Long
        Set<String> tripsIdSet = IdConvert.toStrSet(orderClassifyAttachs.stream().map(OrderClassifyAttachEntity::getTripsId).collect(Collectors.toSet()));
        Set<String> truckIdSet = IdConvert.toStrSet(orderClassifyAttachs.stream().map(OrderClassifyAttachEntity::getTruckId).collect(Collectors.toSet()));
        Set<Long> driverIdSet = orderClassifyAttachs.stream().map(OrderClassifyAttachEntity::getDriverId).collect(Collectors.toSet());

        CompletableFuture<Map<String, TransportTripsDto>> tripsMapFuture = XfCompletableFuture.tripsMapFuture(transportTripsFeign, tripsIdSet);
        CompletableFuture<Map<String, TruckDto>> truckMapFuture = XfCompletableFuture.truckMapFuture(truckFeign, truckIdSet);
        CompletableFuture<Map<Long, UserDTO>> driverMapFuture = XfCompletableFuture.driverMapFuture(userFeign, driverIdSet);

        Set<String> tripsSet = new LinkedHashSet<>();
        Set<String> truckSet = new LinkedHashSet<>();
        Set<String> driverSet = new LinkedHashSet<>();
        Map<String, TransportTripsDto> tripsMap = tripsMapFuture.get();
        Map<String, TruckDto> truckMap = truckMapFuture.get();
        Map<Long, UserDTO> driverMap = driverMapFuture.get();
        for (OrderClassifyAttachEntity orderClassifyAttach : orderClassifyAttachs) {
            // 空值兜底（卡 H-1）：车次/车辆/司机任一被删或跨租户查不到时原实现直接 NPE，
            // 会把整次执行详情打成 500，管理端「阶段结果」整块白屏。这里改为跳过缺失项。
            TransportTripsDto trips = tripsMap.get(IdConvert.toStr(orderClassifyAttach.getTripsId()));
            if (trips != null && StringUtils.isNotBlank(trips.getName())) {
                tripsSet.add(trips.getName());
            }
            TruckDto truck = truckMap.get(IdConvert.toStr(orderClassifyAttach.getTruckId()));
            if (truck != null && StringUtils.isNotBlank(truck.getLicensePlate())) {
                truckSet.add(truck.getLicensePlate());
            }
            UserDTO driver = driverMap.get(orderClassifyAttach.getDriverId());
            if (driver != null && StringUtils.isNotBlank(driver.getName())) {
                driverSet.add(driver.getName());
            }
        }
        orderClassifyLogDTO.setTripsSet(tripsSet);
        orderClassifyLogDTO.setTruckSet(truckSet);
        orderClassifyLogDTO.setDriverSet(driverSet);
    }

    /**
     * 构建当前分类的订单经过的全部机构 和 全部的线路
     *
     * @param item
     * @param orderClassifyLogDTO
     */
    @SneakyThrows
    private void buildTransportLine(OrderClassifyEntity item, OrderClassifyLogDTO orderClassifyLogDTO) {
        CacheLineUseEntity cacheLineUseEntity = cacheLineUseService.getByClassifyId(item.getId());
        Set<String> lineSet = new LinkedHashSet<>();
        Set<String> transportLineSet = new LinkedHashSet<>();
        if (cacheLineUseEntity != null) {
            CacheLineEntity cacheLineEntity = cacheLineService.getById(cacheLineUseEntity.getCacheLineId());
            List<CacheLineDetailEntity> cacheLineDetailEntities = cacheLineDetailService.findByCacheLineId(cacheLineUseEntity.getCacheLineId());
            // 线路ID为 itxinfei-logistics-base String 边界，转 String 集合后远程查询
            Set<String> transportLineIdSet = IdConvert.toStrSet(cacheLineDetailEntities.stream().map(CacheLineDetailEntity::getTransportLineId).collect(Collectors.toSet()));
            CompletableFuture<Map<String, TransportLineDto>> transportLineMapFuture = XfCompletableFuture.transportLineIdMapFuture(transportLineFeign, transportLineIdSet);

            Set<Long> agencySet = new HashSet<>();
            agencySet.add(cacheLineEntity.getStartOrgId());
            agencySet.add(cacheLineEntity.getEndOrgId());
            agencySet.addAll(cacheLineDetailEntities.stream().map(CacheLineDetailEntity::getStartOrgId).collect(Collectors.toSet()));
            agencySet.addAll(cacheLineDetailEntities.stream().map(CacheLineDetailEntity::getEndOrgId).collect(Collectors.toSet()));

            CompletableFuture<Map<Long, OrgDTO>> agnecyMapFu = XfCompletableFuture.agencyMapFuture(orgFeign, null, agencySet, null);
            Map<String, TransportLineDto> transportLineMap = transportLineMapFuture.get();
            Map<Long, OrgDTO> agency = agnecyMapFu.get();

            cacheLineDetailEntities.forEach(cacheLineDetailEntity -> {
                CacheLineDetailDTO cacheLineDetailDTO = new CacheLineDetailDTO();
                BeanUtils.copyProperties(cacheLineDetailEntity, cacheLineDetailDTO);
                // 空值兜底（卡 H-1）：机构/线路被删或跨租户查不到时原实现直接 NPE，整次详情 500
                OrgDTO startAgency = cacheLineDetailDTO.getStartOrgId() == null ? null : agency.get(cacheLineDetailDTO.getStartOrgId());
                if (startAgency != null) {
                    cacheLineDetailDTO.setStartAgency(startAgency.getName());
                }
                OrgDTO endAgency = cacheLineDetailDTO.getEndOrgId() == null ? null : agency.get(cacheLineDetailDTO.getEndOrgId());
                if (endAgency != null) {
                    cacheLineDetailDTO.setEndAgency(endAgency.getName());
                }
                TransportLineDto transportLine = transportLineMap.get(IdConvert.toStr(cacheLineDetailDTO.getTransportLineId()));
                if (transportLine != null && StringUtils.isNotBlank(transportLine.getName())) {
                    transportLineSet.add(transportLine.getName());
                }

                if (StringUtils.isNotBlank(cacheLineDetailDTO.getStartAgency())) {
                    lineSet.add(cacheLineDetailDTO.getStartAgency());
                }
                if (StringUtils.isNotBlank(cacheLineDetailDTO.getEndAgency())) {
                    lineSet.add(cacheLineDetailDTO.getEndAgency());
                }

            });

            orderClassifyLogDTO.setTransportLineSet(transportLineSet);
            orderClassifyLogDTO.setLineSet(lineSet);


            CacheLineDTO cacheLineDTO = new CacheLineDTO();
            BeanUtils.copyProperties(cacheLineEntity, cacheLineDTO);
            orderClassifyLogDTO.setCacheLineDTO(cacheLineDTO);
        }
    }
}
