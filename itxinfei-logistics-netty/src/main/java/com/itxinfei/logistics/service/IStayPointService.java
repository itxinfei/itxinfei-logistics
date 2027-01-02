package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.common.gps.StayPointCandidate;
import com.itxinfei.logistics.entity.StayPoint;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 轨迹停留点 Service（《93》M7）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface IStayPointService extends IService<StayPoint> {

    /**
     * 在线实时持久化：命中停留即插入，同一停留按配置间隔滚动刷新（end_time/时长/类型）。
     *
     * <p>幂等靠两层：① Redis（或本地降级 Map）里的「当前停留起始秒」标记，避免每 10 秒一条 INSERT；
     * ② 表唯一键 {@code uk_truck_start(truck_id, start_time)}，多实例/Redis 失效时由 DB 兜底去重。</p>
     *
     * @param candidate 停留事实；null 或开关关闭时静默返回
     */
    void persistRealtime(StayPointCandidate candidate);

    /**
     * 按车辆 + 时间范围查询停留点（升序，逻辑删除已由插件过滤）。
     *
     * @param truckId 车辆ID字符串
     * @param start   起始时间（可空=不限）
     * @param end     结束时间（可空=不限）
     */
    List<StayPoint> listByTruck(String truckId, LocalDateTime start, LocalDateTime end);

    /**
     * 按订单号查询停留点（升序，逻辑删除已由插件过滤）。
     *
     * <p>订单号来自 work 任务→运单→{@code oms_order.order_no} 的解析结果，
     * 落库在 {@code related_order_id}；供 112 轨迹聚合按订单串起「装/卸两次停留」。</p>
     *
     * @param orderNo 订单号（精确匹配）
     * @param start   起始时间（可空=不限）
     * @param end     结束时间（可空=不限）
     */
    List<StayPoint> listByOrderNo(String orderNo, LocalDateTime start, LocalDateTime end);
}
