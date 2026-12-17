package com.itxinfei.logistics.future;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.util.CustomerRx;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Slf4j
public class CustomerXfCompletableFuture {


    public static final CompletableFuture<Map<Long, AreaDTO>> areaMapFuture(AreaFeign api, Long parentId, Set<Long> areaSet) {
        // D-02 空集守卫（《12》§8.1）：空集合打 Feign 会让下游 findAll 无 WHERE 条件全表扫描
        if (areaSet == null || areaSet.isEmpty()) {
            return CompletableFuture.completedFuture(new HashMap<>());
        }
        // Feign 直接返回裸 List（无 R 包装），远程失败可能为 null，统一通过 CustomerRx 安全取值
        List<AreaDTO> result = api.findAll(parentId, new ArrayList<>(areaSet));
        return AsyncRequestHeaders.supplyAsync(() ->
                CustomerRx.list(result).stream().collect(Collectors.toMap(AreaDTO::getId, vo -> vo)));
    }

    /**
     * 获取机构数据列表
     *
     * @param api        数据接口
     * @param agencyType 机构类型
     * @param ids        机构id列表
     * @return 执行结果
     */
    public static final CompletableFuture<Map<Long, OrgDTO>> agencyMapFuture(OrgFeign api, Integer agencyType, Set<String> ids, Long countyId) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(ids)) {
                return new HashMap<>();
            }
            List<OrgDTO> result = api.list(agencyType, ids.stream().mapToLong(Long::valueOf).boxed().collect(Collectors.toList()), countyId, null, null);
            // 远程调用成功但结果可能为 null，增加判空避免 NPE
            if (result != null) {
                return result.stream().collect(Collectors.toMap(OrgDTO::getId, org -> org));
            }
            return new HashMap<>();
        });
    }

    /**
     * 获取货物信息列表
     *
     * @param api
     * @param cargoSet
     * @return
     */
    public static CompletableFuture<Map<String, OrderCargoDto>> cargoMapFuture(CargoFeign api, Set<String> cargoSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            if (CollectionUtils.isEmpty(cargoSet)) {
                return new HashMap<>();
            }
            List<OrderCargoDto> result = api.list(cargoSet.stream().collect(Collectors.toList()));
            if (!CollectionUtils.isEmpty(result)) {
                // 同一订单历史上可能存在重复货物明细（旧"重复保存"缺陷遗留），toMap 必须给合并策略，否则 Duplicate key 500
                return result.stream().collect(Collectors.toMap(OrderCargoDto::getOrderId, cargoDto -> cargoDto, (v1, v2) -> v1));
            }
            return new HashMap<>();
        });
    }


    /**
     * @param api
     * @param taskPickupDispatchSet
     * @param taskType
     * @return
     */
    public static CompletableFuture<Map<String, TaskPickupDispatchDTO>> taskTranSportMapFuture(PickupDispatchTaskFeign api, Set<String> taskPickupDispatchSet, Integer taskType) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）：空 orderIds 会让下游 findAll 无 WHERE 条件全表扫描
            if (CollectionUtils.isEmpty(taskPickupDispatchSet)) {
                return new HashMap<>();
            }
            TaskPickupDispatchDTO queryDTO = new TaskPickupDispatchDTO();
            queryDTO.setTaskType(taskType);
            // TaskPickupDispatchDTO.orderIds 已 Long 化（订单 ID），调用边界转换
            queryDTO.setOrderIds(taskPickupDispatchSet.stream().map(Long::valueOf).collect(Collectors.toList()));
            List<TaskPickupDispatchDTO> result = api.findAll(queryDTO);
            if (!CollectionUtils.isEmpty(result)) {
                log.info("TaskPickupDispatchDTO result：{}", result);
                result = result.stream().filter(item -> (!PickupDispatchTaskStatus.CANCELLED.getCode().equals(item.getStatus()))).collect(Collectors.toList());
                log.info("TaskPickupDispatchDTO result by duplicate：{}", result);
                // Map 以订单 ID(String) 为键供调用方查询；orderId 为 null 无法入键，先过滤
                return result.stream()
                        .filter(item -> item.getOrderId() != null)
                        .collect(Collectors.toMap(item -> String.valueOf(item.getOrderId()), item -> item, (v1, v2) -> v1));
            }
            return new HashMap<>();
        });
    }

    public static CompletableFuture<Map<String, TransportOrderDTO>> transportOrderMapFuture(TransportOrderFeign api, Set<String> taskPickupDispatchSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            if (CollectionUtils.isEmpty(taskPickupDispatchSet)) {
                return new HashMap<>();
            }
            List<TransportOrderDTO> result = api.findByOrderIds(taskPickupDispatchSet.stream().map(Long::valueOf).collect(Collectors.toList()));
            if (!CollectionUtils.isEmpty(result)) {
                // 一单多运单（拆单/重派/历史补单）时按 orderId 建 Map 会抛 Duplicate key 把整页打成 500，
                // 合并函数保留创建时间最新的一张（列表展示的当前运单），无时间的兜底取先到的一条
                return result.stream()
                        .filter(dto -> dto.getOrderId() != null)
                        .collect(Collectors.toMap(dto -> String.valueOf(dto.getOrderId()), transportOrderDTO -> transportOrderDTO,
                                (v1, v2) -> {
                                    if (v1.getCreateTime() == null) {
                                        return v2;
                                    }
                                    if (v2.getCreateTime() == null) {
                                        return v1;
                                    }
                                    return v1.getCreateTime().isAfter(v2.getCreateTime()) ? v1 : v2;
                                }));
            }
            return new HashMap<>();
        });
    }

}
