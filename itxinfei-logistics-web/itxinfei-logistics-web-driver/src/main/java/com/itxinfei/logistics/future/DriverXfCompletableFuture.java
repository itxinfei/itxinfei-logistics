package com.itxinfei.logistics.future;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.utils.Constant;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.util.DriverBeanUtil;
import com.itxinfei.logistics.util.DriverRx;
import com.itxinfei.logistics.vo.DriverAreaSimpleVo;
import com.itxinfei.logistics.vo.SysUserVo;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class DriverXfCompletableFuture {
    /**
     * 获取map类型用户数据集合
     *
     * @param feign    数据接口
     * @param userSet 用户id列表
     * @return 执行结果
     */
    public static final CompletableFuture<Map> userMapFuture(UserFeign feign, Set<Long> userSet, Integer station, String name, String agencyId) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(userSet)) {
                return new HashMap<>();
            }
            //查询创建者信息列表
            Long stationId = null;
            if (station != null && station == Constant.UserStation.COURIER.getStation()) {
                stationId = StaticStation.COURIER_ID;
            } else if (station != null && station == Constant.UserStation.DRIVER.getStation()) {
                stationId = StaticStation.DRIVER_ID;
            }
            List<UserDTO> userList = new ArrayList<>();
            List<UserDTO> result = feign.list(new ArrayList<>(userSet), stationId, name, StringUtils.isNotEmpty(agencyId) ? Long.valueOf(agencyId) : null);
            if (result != null) {
                userList.addAll(result);
            }
            return userList.stream().map(user -> DriverBeanUtil.parseUser2Vo(user, null, null)).collect(Collectors.toMap(SysUserVo::getUserId, vo -> vo));
        });
    }

    /**
     * 获取机构数据列表
     *
     * @param feign       数据接口
     * @param agencyType 机构类型
     * @param ids        机构id列表
     * @return 执行结果
     */
    public static final CompletableFuture<List<OrgDTO>> agencyListFuture(OrgFeign feign, Integer agencyType, Set<Long> ids, Long countyId) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(ids)) {
                return new ArrayList<>();
            }
            List<OrgDTO> result = feign.list(agencyType, new ArrayList<>(ids), countyId, null, null);
            // 远程调用失败(fallback 返回 null)按空列表降级
            return DriverRx.list(result);
        });
    }

    public static final CompletableFuture<Map> areaMapFuture(AreaFeign feign, Long parentId, Set<Long> areaSet) {
        // D-02 空集守卫（《12》§8.1）：空集合打 Feign 会让下游 findAll 无 WHERE 条件全表扫描
        if (areaSet == null || areaSet.isEmpty()) {
            return CompletableFuture.completedFuture(new HashMap<>());
        }
        List<AreaDTO> result = feign.findAll(parentId, new ArrayList<>(areaSet));
        // 远程调用结果可能为 null，统一通过 DriverRx 安全取值，避免 NPE
        return AsyncRequestHeaders.supplyAsync(() -> DriverRx.list(result).stream().map(DriverBeanUtil::parseArea2Vo).collect(Collectors.toMap(DriverAreaSimpleVo::getId, vo -> vo)));
    }

    public static CompletableFuture<Map> tripMapFuture(TransportTripsFeign feign, Set<String> tripSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(tripSet)) {
                return new HashMap<>();
            }
            List<TransportTripsDto> transportTripsDtoList = feign.findAll(null, new ArrayList<>(tripSet));
            return DriverRx.list(transportTripsDtoList).stream().collect(Collectors.toMap(TransportTripsDto::getId, TransportTripsDto::getName));
        });
    }

    public static CompletableFuture<Map<Long, TaskTransportDTO>> taskTramsportMapFuture(TransportTaskFeign feign, Set<Long> taskTransportSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(taskTransportSet)) {
                return new HashMap<>();
            }
            List<TaskTransportDTO> taskTransportDTOList = new ArrayList<>();
            for (Long s : taskTransportSet) {
                TaskTransportDTO taskTransportDto = feign.findById(s);
                taskTransportDTOList.add(taskTransportDto);
            }
            // R-web-driver-003：findById 返回 null（任务不存在/降级）时 toMap 会 NPE，导致待提货/在途列表整体 500，先过滤
            return taskTransportDTOList.stream()
                    .filter(item -> item != null)
                    .collect(Collectors.toMap(TaskTransportDTO::getId, item -> item));
        });
    }
}
