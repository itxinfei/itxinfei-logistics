package com.itxinfei.logistics.controller;


import com.itxinfei.logistics.DTO.CarInfoDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-03-19
 */
@Slf4j
@Tag(name = "车辆信息")
@Controller
@RequestMapping("business/car")
public class CarController {

    private final TruckFeign truckFeign;

    private final TruckTypeFeign truckTypeFeign;

    private final TruckLicenseFeign truckLicenseFeign;

    public CarController(TruckFeign truckFeign, TruckTypeFeign truckTypeFeign, TruckLicenseFeign truckLicenseFeign) {
        this.truckFeign = truckFeign;
        this.truckTypeFeign = truckTypeFeign;
        this.truckLicenseFeign = truckLicenseFeign;
    }

    @SneakyThrows
    @Operation(summary = "获取车辆信息")
    @Parameter(name = "id", description = "主键", required = true)
    @ResponseBody
    @GetMapping("info")
    public Result info(String id) {
        log.info("获取车辆信息：{}", id);
        TruckDto truckDto = truckFeign.fineById(id);
        log.info("获取车辆信息：{}", truckDto);
        if (truckDto == null) {
            return Result.error(404, "车辆不存在");
        }
        TruckTypeDto truckTypeDto = truckTypeFeign.fineById(truckDto.getTruckTypeId());
        log.info("获取车辆信息 车辆类型：{}", truckTypeDto);

        // R-web-driver-007：车辆类型被删除或远程降级时 fineById 返回 null，
        // 原实现直接 truckTypeDto.getName()/getMeasureXxx() 会 NPE，导致「获取车辆信息」整体 500；
        // 这里缺失就留空，保证车辆本体信息仍可正常返回
        String carModel = "";
        String carSize = "";
        if (truckTypeDto != null) {
            carModel = StringUtils.defaultString(truckTypeDto.getName());
            carSize = str(truckTypeDto.getMeasureLong()) + "*" + str(truckTypeDto.getMeasureWidth()) + "*" + str(truckTypeDto.getMeasureHigh());
        }

        TruckLicenseDto truckLicenseDto = null;
        if (StringUtils.isNotEmpty(truckDto.getTruckLicenseId())) {
            truckLicenseDto = truckLicenseFeign.fineById(truckDto.getTruckLicenseId());
            log.info("获取车辆信息 车辆行驶证信息：{}", truckLicenseDto);
        }

        return Result.ok().put("data", CarInfoDTO.builder()
                .brand(truckDto.getBrand())
                .carModel(carModel)
                .carSize(carSize)
                .id(truckDto.getId())
                .licensePlate(truckDto.getLicensePlate())
                .load(truckDto.getAllowableLoad() == null ? "" : truckDto.getAllowableLoad().toString())
                .picture(truckLicenseDto != null ? truckLicenseDto.getPicture() : "").build());
    }

    /** 尺寸字段统一转字符串，null 输出空串（R-web-driver-007） */
    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
