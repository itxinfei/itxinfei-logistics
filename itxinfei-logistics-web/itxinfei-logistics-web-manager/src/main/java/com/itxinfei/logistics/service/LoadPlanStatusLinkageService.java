package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.vo.dispatch.StatusLinkageVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 车辆/司机状态联动聚合（CAP-02 / C14b 第 10 步）。
 *
 * <p>只读聚合 base 侧两个准入门禁源头状态：车辆故障（base_truck.fault = 1）与
 * 司机离岗（base_truck_driver.duty_status = 0）。三段 Feign 调用各自独立降级，
 * 任一上游不可用时只返回空列表并告警，不阻断调度看板的其余数据。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoadPlanStatusLinkageService {

    private final TruckFeign truckFeign;
    private final DriverFeign driverFeign;
    private final UserFeign userFeign;

    /** 车辆故障态：1 故障中（与 common LoadCapacityCalculator 同口径） */
    private static final int TRUCK_FAULT = 1;
    /** 司机在岗态：0 离岗（与 common LoadCapacityCalculator 同口径） */
    private static final int DRIVER_OFF_DUTY = 0;

    public StatusLinkageVO statusLinkage() {
        StatusLinkageVO vo = new StatusLinkageVO();
        vo.setFaultTrucks(faultTrucks());
        vo.setOffDutyDrivers(offDutyDrivers());
        return vo;
    }

    private List<StatusLinkageVO.StatusItem> faultTrucks() {
        List<TruckDto> trucks;
        try {
            trucks = truckFeign.findAll(null, null);
        } catch (Exception e) {
            log.warn("[CAP-02] 车辆列表查询失败，状态联动降级为空列表: {}", e.getMessage());
            return Collections.emptyList();
        }
        if (trucks == null) {
            return Collections.emptyList();
        }
        List<StatusLinkageVO.StatusItem> items = new ArrayList<>();
        for (TruckDto truck : trucks) {
            if (truck != null && Integer.valueOf(TRUCK_FAULT).equals(truck.getFault())) {
                String plate = truck.getLicensePlate();
                items.add(new StatusLinkageVO.StatusItem(
                        str(truck.getId()),
                        plate != null && !plate.isBlank() ? plate : "车辆 #" + truck.getId(),
                        null));
            }
        }
        return items;
    }

    private List<StatusLinkageVO.StatusItem> offDutyDrivers() {
        List<TruckDriverDto> drivers;
        try {
            // findAllDriver(null, null) 在 base 侧会短路返回空列表（防全表扫），
            // 这里必须走支持空 ids 的 findAll(null) 才能拿到全量司机在岗态
            drivers = driverFeign.findAll(null);
        } catch (Exception e) {
            log.warn("[CAP-02] 司机列表查询失败，状态联动降级为空列表: {}", e.getMessage());
            return Collections.emptyList();
        }
        if (drivers == null) {
            return Collections.emptyList();
        }
        List<TruckDriverDto> offDuty = new ArrayList<>();
        for (TruckDriverDto driver : drivers) {
            if (driver != null && Integer.valueOf(DRIVER_OFF_DUTY).equals(driver.getDutyStatus())) {
                offDuty.add(driver);
            }
        }
        if (offDuty.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, String> userNameById = loadUserNames(offDuty);
        List<StatusLinkageVO.StatusItem> items = new ArrayList<>();
        for (TruckDriverDto driver : offDuty) {
            Long userId = parseLong(driver.getUserId());
            String name = userNameById.get(userId);
            items.add(new StatusLinkageVO.StatusItem(
                    str(driver.getId()),
                    name != null && !name.isBlank() ? name : "司机 #" + driver.getId(),
                    driver.getUserId()));
        }
        return items;
    }

    /**
     * 按司机关联账号 id 批量取姓名；用户服务不可用时返回空 Map，由调用方回落到档案 id 展示。
     */
    private Map<Long, String> loadUserNames(List<TruckDriverDto> drivers) {
        List<Long> userIds = new ArrayList<>();
        for (TruckDriverDto driver : drivers) {
            Long userId = parseLong(driver.getUserId());
            if (userId != null) {
                userIds.add(userId);
            }
        }
        if (userIds.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            List<UserDTO> users = userFeign.list(userIds, null, null, null);
            if (users == null) {
                return Collections.emptyMap();
            }
            Map<Long, String> nameById = new HashMap<>();
            for (UserDTO user : users) {
                if (user != null && user.getId() != null) {
                    nameById.put(user.getId(), user.getName());
                }
            }
            return nameById;
        } catch (Exception e) {
            log.warn("[CAP-02] 司机姓名富化失败，回落档案 id 展示: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
