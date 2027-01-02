package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.TrackRouteVO;
import com.itxinfei.logistics.entity.StayPoint;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 轨迹纠偏与停留点查询服务（《93》§SPEC-3.5 / §SPEC-4.2）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface ITrackService {

    /**
     * 轨迹回放（沿道路）：原始点 → 抽稀 → 逐段取路（L2 缓存 + web-manager 内部批量端点，失败降级直线）。
     *
     * @param truckId       车辆ID
     * @param start         起始时间（可空=不限）
     * @param end           结束时间（可空=不限）
     * @param simplifyLevel 抽稀档位 HIGH/MEDIUM/LOW（可空=按 smartSimplify 缺省档）
     */
    TrackRouteVO getTrackRoute(Long truckId, LocalDateTime start, LocalDateTime end, String simplifyLevel);

    /**
     * 停留点列表（升序）。
     *
     * @param truckId 车辆ID字符串
     */
    List<StayPoint> listStays(String truckId, LocalDateTime start, LocalDateTime end);

    /**
     * 按订单号查停留点（升序）。
     *
     * @param orderNo 订单号（{@code oms_order.order_no}）
     */
    List<StayPoint> listStaysByOrderNo(String orderNo, LocalDateTime start, LocalDateTime end);

    /** 停留点详情；不存在返回 null（多租户条件由插件自动追加） */
    StayPoint getStayDetail(Long id);
}
