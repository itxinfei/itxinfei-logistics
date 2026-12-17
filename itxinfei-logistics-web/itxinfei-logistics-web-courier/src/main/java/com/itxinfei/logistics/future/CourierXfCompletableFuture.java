package com.itxinfei.logistics.future;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.util.CourierRx;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 快递员 BFF 异步富化。
 *
 * <p>统一使用 {@link AsyncRequestHeaders#supplyAsync} 在 ForkJoinPool 线程执行 Feign 调用，
 * 该工具会把主线程请求的 userid / tenantId 头快照传入异步线程（RequestContextHolder 基于
 * ThreadLocal 不会自动传播），否则下游（itxinfei-logistics-oms/itxinfei-logistics-base）多租户插件回落 {@code tenant_id=0}，
 * 按 id 批量查询恒空，组装 DTO 时 NPE 返回 500。禁止在此直接用裸
 * {@code CompletableFuture.supplyAsync} 做跨服务富化。
 */
public class CourierXfCompletableFuture {

    public static final CompletableFuture<Map<Long, AreaDTO>> areaMapFuture(AreaFeign api, Long parentId, Set<Long> areaSet) {
        // D-02 空集守卫（《12》§8.1）：空集合打 Feign 会让下游 findAll 无 WHERE 条件全表扫描
        if (areaSet == null || areaSet.isEmpty()) {
            return CompletableFuture.completedFuture(new HashMap<>());
        }
        return AsyncRequestHeaders.supplyAsync(() -> {
            // 修改点：远程调用结果可能为 null（fallback），统一通过 CourierRx 安全取值，避免 NPE
            List<AreaDTO> result = CourierRx.list(api.findAll(parentId, new ArrayList<>(areaSet)));
            return result.stream().collect(Collectors.toMap(AreaDTO::getId, vo -> vo));
        });
    }

    /**
     * 获取机构数据列表
     *
     * @param api        数据接口
     * @param agencyType 机构类型
     * @param ids        机构id列表
     * @return 执行结果
     */
    public static final CompletableFuture<Map<Long, OrgDTO>> agencyMapFuture(OrgFeign api, Integer agencyType, Set<Long> ids, Long countyId) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(ids)) {
                return new HashMap<>();
            }
            // 修改点：Feign 裸返回可能为 null，统一通过 CourierRx 安全取值，避免 NPE
            List<OrgDTO> result = CourierRx.list(api.list(agencyType, new ArrayList<>(ids), countyId, null, null));
            return result.stream().collect(Collectors.toMap(OrgDTO::getId, org -> org));
        });
    }

    /**
     * 批量获取订单信息
     *
     * @param api
     * @param orderSet
     * @return
     */
    public static CompletableFuture<Map<String, OrderDTO>> orderMapFuture(OrderFeign api, Set<Long> orderSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(orderSet)) {
                return new HashMap<>();
            }
            // 修改点：Feign 直接返回 List 可能为 null，统一通过 CourierRx 安全取值；OrderFeign 仍为 String 契约，边界转换
            List<OrderDTO> result = CourierRx.list(api.findByIds(orderSet.stream().map(String::valueOf).collect(Collectors.toList())));
            return result.stream().collect(Collectors.toMap(OrderDTO::getId, item -> item));
        });
    }

    /**
     * 批量获取运单信息
     *
     * @param api
     * @param orderSet
     * @return
     */
    public static CompletableFuture<Map<Long, TransportOrderDTO>> tranOrderMapFuture(TransportOrderFeign api, Set<Long> orderSet) {
        return AsyncRequestHeaders.supplyAsync(() -> {
            // D-02 空集守卫（《12》§8.1）
            if (CollectionUtils.isEmpty(orderSet)) {
                return new HashMap<>();
            }
            // 修改点：Feign 直接返回 List 可能为 null，统一通过 CourierRx 安全取值
            List<TransportOrderDTO> result = CourierRx.list(api.findByOrderIds(new ArrayList<>(orderSet)));
            return result.stream().collect(Collectors.toMap(TransportOrderDTO::getOrderId, item -> item, (v1, v2) -> v1));
        });
    }
}
