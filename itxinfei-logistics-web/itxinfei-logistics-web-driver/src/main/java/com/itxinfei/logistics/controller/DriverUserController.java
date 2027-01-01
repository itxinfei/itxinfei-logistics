package com.itxinfei.logistics.controller;


import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.DriverUserProfileDTO;
import com.itxinfei.logistics.DTO.angency.FleetDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.feign.DriverJobFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.agency.FleetFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-03-19
 */
@Slf4j
@Tag(name = "用户管理")
@Controller
@RequestMapping("user")
public class DriverUserController {

    @Autowired
    private UserFeign userFeign;

    @Autowired
    private OrgFeign orgFeign;

    @Autowired
    private FleetFeign fleetFeign;

    @Autowired
    private DriverFeign driverFeign;

    @Autowired
    private DriverJobFeign driverJobFeign;

    @Autowired
    private TransportTaskFeign transportTaskFeign;

    @Autowired
    private TruckFeign truckFeign;


    @SneakyThrows
    @Operation(summary = "我的信息")
    @ResponseBody
    @GetMapping("profile")
    public Result profile() {

        //  获取司机id  并放入参数
        String driverId = RequestContext.getUserId();
        log.info("司机端-登录用户：{}", driverId);
        // 基本信息（远程失败返回 null）
        UserDTO user = userFeign.get(IdUtils.parseOrNull(driverId));
        if (user == null) {
            return Result.error(404, "用户不存在");
        }
        log.info("司机端-登录用户：{}", user);
        // 司机信息
        TruckDriverDto truckDriverDto = driverFeign.findOneDriver(driverId);
        log.info("司机端-司机信息：{}", truckDriverDto);

        // 司机任务信息
        String truckId = null;
        String licensePlate = null;
        String transportTaskId = null;
        if (truckDriverDto != null) {
            DriverJobDTO driverJobDto = new DriverJobDTO();
            driverJobDto.setStatus(DriverJobStatus.PROCESSING.getCode());
            driverJobDto.setDriverId(IdUtils.parseOrNull(driverId));
            List<DriverJobDTO> driverJobDtos = driverJobFeign.findAll(driverJobDto);
            log.info("司机端-在途任务：{}", driverJobDtos);
            if (!CollectionUtils.isEmpty(driverJobDtos)) {
                driverJobDto = driverJobDtos.get(0);
                Long taskTransportId = driverJobDto.getTaskTransportId();
                TaskTransportDTO transportTaskDto = transportTaskFeign.findById(taskTransportId);
                log.info("司机端-在途任务详情：{}", transportTaskDto);
                if (transportTaskDto != null) {
                    transportTaskId = String.valueOf(transportTaskDto.getId());
                    Long dtoTruckId = transportTaskDto.getTruckId();
                    if (dtoTruckId != null) {
                        truckId = String.valueOf(dtoTruckId);
                        TruckDto truckDto = truckFeign.fineById(truckId);
                        log.info("司机端-车辆信息：{}", truckDto);
                        if (truckDto != null) {
                            licensePlate = truckDto.getLicensePlate();
                        }
                    }
                }
            }
        }
        // 所属机构（远程失败返回 null）
        OrgDTO org = orgFeign.get(user.getOrgId());
        if (org == null) {
            return Result.error(404, "机构不存在");
        }
        FleetDto fleetDto = null;
        OrgDTO fleetOrg = null;
        if (truckDriverDto != null && StringUtils.isNotEmpty(truckDriverDto.getFleetId())) {
            // 车队信息
            fleetDto = fleetFeign.fineById(truckDriverDto.getFleetId());
            log.info("司机端-车队信息：{}", fleetDto);
            // 运转中心
            if (fleetDto != null && StringUtils.isNotEmpty(fleetDto.getAgencyId())) {
                // R-web-driver-008：agencyId 为非数字脏数据时 parseOrNull 返回 null，跳过富化，
                // 不再裸 Long.valueOf 抛 NumberFormatException 导致「我的信息」整体 500
                Long agencyOrgId = IdUtils.parseOrNull(fleetDto.getAgencyId());
                if (agencyOrgId != null) {
                    fleetOrg = orgFeign.get(agencyOrgId);
                }
            }
        }

        return Result.ok().put("data", DriverUserProfileDTO.builder()
                .id(user.getId().toString())
                .avatar(user.getAvatar())
                .name(user.getName())
                .phone(user.getMobile())
                .manager(org.getManager())
                .team(fleetDto != null ? fleetDto.getName() : "")
                .transport(org != null ? org.getName() : "")
                .truckId(truckId)
                .licensePlate(licensePlate)
                .transportTaskId(transportTaskId)
                .userNumber(driverId)
                .build());
    }
}
