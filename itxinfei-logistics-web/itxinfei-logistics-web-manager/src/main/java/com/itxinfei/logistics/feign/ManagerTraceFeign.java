package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 管理端全链路轨迹 Feign（指向 itxinfei-logistics-netty）。
 *
 * <p>消费 netty {@code GET /trace/byTasks}（按运输任务批量取 GPS 点）与
 * {@code GET /trace/staysByOrder}（按订单号取停留点，《93》M7 §SPEC-3.7 供给）。
 * 契约与 web-customer 的 {@code TraceFeign} 完全一致，差别只在消费方：本端服务管理端
 * （调度/运营经理看全部订单轨迹），判权走 BFF 权限码，不叠加 member 归属校验；
 * 与同包的 {@code GpsTraceFeign}/{@code ManagerNettyTraceFeign}（车辆最新位置）不是同一用途，勿混。</p>
 */
@FeignClient(name = "itxinfei-logistics-netty", path = "/trace")
public interface ManagerTraceFeign {

    /**
     * 按运输任务ID批量查询轨迹点。
     *
     * @param taskIds 运输任务ID列表（去重后单批不超过 50 个，超出由调用方分片）
     * @return Result.data 为轨迹点列表（通用 Map，含 transportTaskId/lng/lat/reportTime）
     */
    @GetMapping("/byTasks")
    Result byTasks(@RequestParam("taskIds") List<String> taskIds);

    /**
     * 按订单号查停留点。
     *
     * @param orderNo   订单号（oms_order.order_no）
     * @param startTime 起始时间（yyyy-MM-dd HH:mm:ss，可空=不限）
     * @param endTime   结束时间（同上，可空=不限）
     * @return Result.data 为停留点列表（升序，含 startTime/centerLng/centerLat/durationSeconds/stayType）
     */
    @GetMapping("/staysByOrder")
    Result staysByOrder(@RequestParam("orderNo") String orderNo,
                        @RequestParam(value = "startTime", required = false) String startTime,
                        @RequestParam(value = "endTime", required = false) String endTime);
}
