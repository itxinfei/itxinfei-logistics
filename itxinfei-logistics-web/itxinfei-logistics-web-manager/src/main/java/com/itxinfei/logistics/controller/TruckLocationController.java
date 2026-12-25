package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.vo.base.transforCenter.business.TruckLocationVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.CollectionUtils;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("transfor-center")
@Tag(name = "位置查询")
@Slf4j
public class TruckLocationController {
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TruckTypeFeign truckTypeFeign;
    @Autowired
    private TransportTaskFeign transportTaskFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;


    @Operation(summary = "获取车辆位置详情")
    @GetMapping("truck-place-info/{id}")
    @SaCheckPermission("truck:detail")
    public TruckLocationVo findTruckById(@PathVariable(name = "id") String id) {
        TruckLocationVo truckLocationVo = new TruckLocationVo();
        TruckDto truck = truckFeign.fineById(id);
        if (ObjectUtils.isEmpty(truck)) {
            return truckLocationVo;
        }
        truckLocationVo.setLicensePlate(truck.getLicensePlate());

        TruckTypeDto truckTypeDto = truckTypeFeign.fineById(truck.getTruckTypeId());
        if (!ObjectUtils.isEmpty(truckTypeDto)) {
            truckLocationVo.setTruckTypeName(truckTypeDto.getName());
        }

        TaskTransportDTO taskTransportDto = new TaskTransportDTO();
        // 下游 DTO 的字符串 id 统一走 IdUtils：非法/空置 null，避免 NFE 落 500
        taskTransportDto.setTruckId(IdUtils.parseOrNull(truck.getId()));
        taskTransportDto.setStatus(TransportTaskStatus.PROCESSING.getCode());
        List<TaskTransportDTO> transportTaskDtos = transportTaskFeign.findAll(taskTransportDto);
        if (CollectionUtils.isEmpty(transportTaskDtos)) {
            return truckLocationVo;
        }

        taskTransportDto = transportTaskDtos.get(0);
        Long currentTripsId = taskTransportDto.getTripsId();
        List<TransportTripsTruckDriverDto> transportTripsTruckDriverDtos = transportTripsFeign.findAllTruckDriverTransportTrips(
                currentTripsId == null ? null : String.valueOf(currentTripsId), truck.getId(), null, null);
        if (CollectionUtils.isEmpty(transportTripsTruckDriverDtos)) {
            return truckLocationVo;
        }

        TransportTripsTruckDriverDto transportTripsTruckDriverDto = transportTripsTruckDriverDtos.get(0);
        String userId = transportTripsTruckDriverDto.getUserId();
        // 下游 DTO 的字符串 id 统一走 IdUtils：非法直接跳过，避免 NFE 落 500
        Long driverUserId = IdUtils.parseOrNull(userId);
        UserDTO user = driverUserId == null ? null : userFeign.get(driverUserId);
        if (user != null) {
            truckLocationVo.setName(user.getName());
            truckLocationVo.setMobile(user.getMobile());
            truckLocationVo.setAvatar(user.getAvatar());
        }

        return truckLocationVo;
    }
}
