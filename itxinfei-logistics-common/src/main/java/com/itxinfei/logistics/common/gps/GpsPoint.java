package com.itxinfei.logistics.common.gps;

import java.time.LocalDateTime;

/**
 * 轨迹点（《93》§SPEC-3.4 抽稀算法输入/输出的最小单元）。
 *
 * <p>为什么单独定义而不复用 {@code LocationEntity}：{@code LocationEntity} 是 netty 设备接入层的
 * 传输对象（坐标在落库前才统一为 WGS84），而抽稀是纯几何计算，不应依赖任何模块的接入层类型。
 * common 只放几何无关依赖的最小契约，netty/web 各自把自己的点转换成它。</p>
 *
 * <p><b>坐标序</b>：{@code lng} 在前、{@code lat} 在后，与 {@code "lng,lat"} 字符串契约一致，
 * 避免调用方在 (lat,lng)/(lng,lat) 之间反复横跳（历史上踩过坑）。坐标系不做强制，
 * 由使用方保证整条轨迹一致（本仓口径：存库与计算均 WGS84）。</p>
 *
 * @param lng        经度
 * @param lat        纬度
 * @param reportTime 上报时间（可空：抽稀算法不用，仅用于抽稀结果向前端标注时间）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record GpsPoint(double lng, double lat, LocalDateTime reportTime) {

    /** 不带时间的构造（纯几何场景） */
    public GpsPoint(double lng, double lat) {
        this(lng, lat, null);
    }

    /** 紧凑字符串，便于日志与缓存 key 排查 */
    @Override
    public String toString() {
        return reportTime == null
                ? String.format("(%.6f,%.6f)", lng, lat)
                : String.format("(%.6f,%.6f@%s)", lng, lat, reportTime);
    }
}
