package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.entity.LocationRecord;
import com.itxinfei.logistics.entity.StayPoint;

import java.util.List;

/**
 * 轨迹纠偏出参（《93》§SPEC-4.2 TrackRouteVO）。
 *
 * <p>三部分职责不同：{@code routePolyline} 是沿道路的展示线（BD09，可含降级段），
 * {@code rawPoints} 是原始 GPS 点（lng/lat=WGS84、bd09Lng/bd09Lat=BD09，与既有轨迹端点同口径），
 * {@code stayPoints} 是该时间范围内的停留点。前端默认渲染沿道路线，并提供「原始/沿道路」切换。</p>
 *
 * @param routePolyline 沿道路分段（顺序即行驶顺序）
 * @param stayPoints    停留点列表（升序）
 * @param rawPoints     原始轨迹点（升序，已做坐标归一）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record TrackRouteVO(List<TrackSegmentVO> routePolyline,
                           List<StayPoint> stayPoints,
                           List<LocationRecord> rawPoints) {
}
