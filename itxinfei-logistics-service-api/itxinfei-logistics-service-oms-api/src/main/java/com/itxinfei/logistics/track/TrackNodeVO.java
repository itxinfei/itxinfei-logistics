package com.itxinfei.logistics.track;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

/**
 * 全链路轨迹单个节点（《112》§SPEC-2.3 Step4「按时间升序合并 GPS + 里程碑」的载体）。
 *
 * <p>统一节点结构：业务节点只有时间（lng/lat 为 null），GPS 点与停留点带坐标。
 * 坐标一律 <b>WGS84</b>——与旧接口 {@code /orderTrace/trace} 的出参一致，客户端 H5 自行
 * safeToGcj02 转 GCJ-02 上图（mobile customer track.vue），避免出现第二套坐标系口径。</p>
 *
 * @param type    节点类型，取 {@link TrackNodeType}#name()
 * @param time    节点时间（可空：下游偶发缺时间的点不落时间线）
 * @param lng     经度（WGS84；业务节点为 null）
 * @param lat     纬度（WGS84；业务节点为 null）
 * @param label   展示文案（如「已下单」「停留·装货 45分钟」）
 * @param subLabel 副标题（如关联订单号；可空。v1 不放姓名/电话/车牌，规避脱敏面）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
public record TrackNodeVO(String type,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime time,
                          Double lng,
                          Double lat,
                          String label,
                          String subLabel) {

    /** 是否带可用坐标（供前端直接判断能否上图） */
    public boolean hasCoordinate() {
        return lng != null && lat != null;
    }
}
