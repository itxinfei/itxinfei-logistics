package com.itxinfei.logistics.future;

import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Slf4j
public class XfCompletableFuture {
    /**
     * 获取机构数据列表
     *
     * @param feign      数据接口
     * @param agencyType 机构类型
     * @param ids        机构id列表
     * @return 执行结果
     */
    public static final CompletableFuture<Map<Long, OrgDTO>> agencyMapFuture(OrgFeign feign, Integer agencyType, Set<Long> ids, Long countyId) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            log.info("agencyMapFuture : {} , {} , {}", agencyType, ids, countyId);
            List<Long> idList = new ArrayList<>(ids);
            if (!CollectionUtils.isEmpty(idList)) {
                List<OrgDTO> result = feign.list(agencyType,
                        idList,
                        countyId,
                        null,
                        new ArrayList<>());
                if (result != null) {
                    return result.stream().collect(Collectors.toMap(OrgDTO::getId, org -> org));
                }
            }
            return new HashMap<>();
        });
    }

    public static CompletableFuture<Map<Long, OrgDTO>> businessHallMapFuture(OrgFeign feign, Set<Long> set) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(set)) {
                return new HashMap<>();
            }
            List<Long> list = new ArrayList<>(set);
            List<OrgDTO> orgs = feign.listByCountyIds(OrgType.BUSINESS_HALL.getType(), list);
            if (orgs == null) {
                return new HashMap<>();
            }
            return orgs.stream().collect(Collectors.toMap(OrgDTO::getCountyId, value -> value));
        });
    }

    public static CompletableFuture<Map<String, String>> agencyScopeMapFuture(AgencyScopeFeign feign, Set<String> set) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(set)) {
                return new HashMap<>();
            }
            List<String> list = set.stream().collect(Collectors.toList());
            List<AgencyScopeDto> agencyScopeDtos = feign.findAllAgencyScope(null, null, null, list);
            return agencyScopeDtos.stream().collect(Collectors.toMap(AgencyScopeDto::getAreaId, value -> value.getAgencyId()));
        });
    }

    public static CompletableFuture<Map<String, OrderCargoDto>> orderCargoMapFuture(CargoFeign feign, Set<String> set) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(set)) {
                return new HashMap<>();
            }
            List<String> list = set.stream().collect(Collectors.toList());
            List<OrderCargoDto> orderCargoDtos = feign.list(list);
            return orderCargoDtos.stream().collect(Collectors.toMap(OrderCargoDto::getOrderId, value -> value));
        });
    }

    public static CompletableFuture<Map<String, TransportLineDto>> transportLineIdMapFuture(TransportLineFeign api, Set<String> transportLineIdSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(transportLineIdSet)) {
                return new HashMap<>();
            }
            List<String> list = transportLineIdSet.stream().collect(Collectors.toList());
            List<TransportLineDto> result = api.findAll(list, null, null);
            return result.stream().collect(Collectors.toMap(TransportLineDto::getId, item -> item));
        });
    }

    public static CompletableFuture<Map<String, TransportTripsDto>> tripsMapFuture(TransportTripsFeign api, Set<String> tripsIdSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(tripsIdSet)) {
                return new HashMap<>();
            }
            List<String> list = tripsIdSet.stream().collect(Collectors.toList());
            List<TransportTripsDto> result = api.findAll(null, list);
            // 远程调用失败(fallback 返回 null)时返回空 Map，避免 NPE
            if (result == null) {
                return new HashMap<>();
            }
            return result.stream().collect(Collectors.toMap(TransportTripsDto::getId, item -> item));
        });
    }

    public static CompletableFuture<Map<String, TruckDto>> truckMapFuture(TruckFeign api, Set<String> truckIdSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(truckIdSet)) {
                return new HashMap<>();
            }
            List<String> list = truckIdSet.stream().collect(Collectors.toList());
            List<TruckDto> result = api.findAll(list, null);
            return result.stream().collect(Collectors.toMap(TruckDto::getId, item -> item));
        });
    }

    public static CompletableFuture<Map<Long, UserDTO>> driverMapFuture(UserFeign api, Set<Long> driverIdSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(driverIdSet)) {
                return new HashMap<>();
            }
            List<Long> list = new ArrayList<>(driverIdSet);

            List<UserDTO> result = api.list(list, null, null, null);
            if (result != null) {
                return result.stream().collect(Collectors.toMap(UserDTO::getId, item -> item));
            }
            return new HashMap<>();
        });
    }

    public static final CompletableFuture<Map<Long, AreaDTO>> areaMapFuture(AreaFeign api, Long parentId, Set<Long> areaSet) {
        // D-02 空集守卫（《12》§8.1）：空集合打 Feign 会让下游 findAll 无 WHERE 条件全表扫描
        if (areaSet == null || areaSet.isEmpty()) {
            return CompletableFuture.completedFuture(new HashMap<>());
        }
        // P1 #7：原实现先在提交线程同步远程取数、再异步转 Map，等于把 Feign 往返搬回了主流程；
        // 改为整体丢进异步任务，让"取数 + 转 Map"都发生在池内
        return AsyncRequestHeaders.supplyAsync(() -> {
                    List<AreaDTO> result = api.findAll(parentId, new ArrayList<>(areaSet));
                    if (result == null) {
                        return new HashMap<Long, AreaDTO>();
                    }
                    return result.stream().collect(Collectors.toMap(AreaDTO::getId, vo -> vo));
                });
    }
}
