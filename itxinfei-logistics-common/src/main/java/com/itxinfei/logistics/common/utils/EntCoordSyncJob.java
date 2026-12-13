package com.itxinfei.logistics.common.utils;

import java.util.List;
import java.util.Map;

/**
 * 区域多边形命中判定（纯计算，无外网依赖）。
 *
 * <p>批3（多厂商地图改造·MapGeoClient 收敛）后，本类原先持有的百度 HTTP 调用
 * （地理编码/逆地理/驾车距离）已全部迁往 {@code com.itxinfei.logistics.common.geo.GeoClient}
 * 唯一出口，此处仅保留 {@link #isInScope} 围栏命中纯计算，勿再往回加外呼。</p>
 *
 * <p>内部委托 {@link PolygonFence} 实现，复用其 bbox 粗筛 + Path2D 精确判定 + parseCoord 防御性处理。
 * 老入口保持不变，内部已无独立实现。</p>
 */
public class EntCoordSyncJob {

    /**
     * 判断点是否在区域内。
     *
     * <p>两步判定：先 bbox 粗筛（O(1)），不命中直接返回 false；
     * 命中再进 Path2D 精确射线法。polygon 异常（null/点数不足/非法坐标）一律返回 false，
     * 不向外抛。</p>
     *
     * <p>同一 polygon 被多次判定时，推荐直接构造 {@link PolygonFence} 实例复用，
     * 可连 bbox/Path2D 预计算一起省掉。</p>
     *
     * @param polygon   区域经纬度集合（元素为 {@code Map<"lng"|"lat", ...>}）
     * @param longitude 经度
     * @param latitude  纬度
     * @return 是否命中；polygon 非法/坐标解析失败也返回 false
     */
    public static boolean isInScope(List<Map> polygon, double longitude, double latitude) {
        if (polygon == null || polygon.size() < 3) {
            return false;
        }
        try {
            return new PolygonFence(polygon).contains(longitude, latitude);
        } catch (Exception e) {
            // PolygonFence 构造器或 parseCoord 异常（非法坐标字符串/Null 元素）→ 保守返回 false
            return false;
        }
    }
}
