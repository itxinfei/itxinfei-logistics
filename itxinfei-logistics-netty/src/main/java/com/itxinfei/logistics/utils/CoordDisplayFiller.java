package com.itxinfei.logistics.utils;

import com.itxinfei.logistics.entity.LocationRecord;
import com.itxinfei.logistics.enums.CoordSystem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 轨迹查询出参坐标归一化（唯一实现，供各查询端点与 M7 轨迹纠偏共用）。
 *
 * <p>从 {@code GpsTraceController#fillDisplayCoords} 抽出：原先只有轨迹查询在用，
 * M7 的 TrackService 也要输出同口径的原始点，两处各写一份必然漂移。</p>
 *
 * <p>规则（2026-10-17 拍板，BDS-01）：
 * <ul>
 *   <li>{@code lng/lat} 恒为 <b>WGS84</b>：历史 BD09/GCJ02 行反解归一，移动三端拿到后做
 *       wgs84→gcj02 渲染才正确；</li>
 *   <li>{@code bd09Lng/bd09Lat} 恒为 <b>BD09</b>：管理端百度底图直用，前端不做转换。</li>
 * </ul>
 * 先基于库内原值算 BD09 出参，再反解改写 lng/lat，避免串扰；行标 4(CGCS2000) 按 WGS84 处理。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public final class CoordDisplayFiller {

    private CoordDisplayFiller() {
    }

    public static void fill(List<LocationRecord> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (LocationRecord record : records) {
            if (record.getLongitude() == null || record.getLatitude() == null) {
                continue;
            }
            double srcLng = record.getLongitude().doubleValue();
            double srcLat = record.getLatitude().doubleValue();
            int coordCode = record.getCoordSystem() != null
                    ? record.getCoordSystem() : CoordSystem.BD09.getNumericCode();

            double[] bd09;
            if (coordCode == CoordSystem.GCJ02.getNumericCode()) {
                bd09 = CoordTransform.gcj02ToBd09(srcLng, srcLat);
            } else if (coordCode == CoordSystem.WGS84.getNumericCode()
                    || coordCode == CoordSystem.CGCS2000.getNumericCode()) {
                bd09 = CoordTransform.wgs84ToBd09(srcLng, srcLat);
            } else {
                bd09 = new double[]{srcLng, srcLat};
            }
            record.setBd09Lng(BigDecimal.valueOf(bd09[0]).setScale(6, RoundingMode.HALF_UP));
            record.setBd09Lat(BigDecimal.valueOf(bd09[1]).setScale(6, RoundingMode.HALF_UP));

            if (coordCode == CoordSystem.BD09.getNumericCode()) {
                double[] wgs = CoordTransform.bd09ToWgs84(srcLng, srcLat);
                record.setLongitude(BigDecimal.valueOf(wgs[0]).setScale(6, RoundingMode.HALF_UP));
                record.setLatitude(BigDecimal.valueOf(wgs[1]).setScale(6, RoundingMode.HALF_UP));
            } else if (coordCode == CoordSystem.GCJ02.getNumericCode()) {
                double[] wgs = CoordTransform.gcj02ToWgs84(srcLng, srcLat);
                record.setLongitude(BigDecimal.valueOf(wgs[0]).setScale(6, RoundingMode.HALF_UP));
                record.setLatitude(BigDecimal.valueOf(wgs[1]).setScale(6, RoundingMode.HALF_UP));
            }
        }
    }
}
