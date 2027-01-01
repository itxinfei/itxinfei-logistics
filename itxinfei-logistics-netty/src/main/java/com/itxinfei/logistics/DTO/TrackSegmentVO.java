package com.itxinfei.logistics.DTO;

import java.util.List;

/**
 * 沿道路轨迹的一个分段（《93》§SPEC-3.5）。
 *
 * <p>抽稀后相邻两点之间是一段：走 L2 Redis 缓存 → web-manager 内部批量端点（0.0001° 精度）
 * → 失败降级直线。 {@code fallback=true} 表示该段是直线近似（M1 不可用/超时/限流），
 * 前端渲染虚线 + tooltip「路径规划降级：直线近似」，且<b>不得</b>用于计费/里程考核。</p>
 *
 * <p>坐标为 <b>BD09</b>（百度底图直渲染，与 M1 出参口径一致）；点数通常远小于原始 GPS 点。</p>
 *
 * @param points   折线点 {@code [[lng,lat], ...]}（BD09）
 * @param fallback 是否直线降级段
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record TrackSegmentVO(List<List<Double>> points, boolean fallback) {
}
