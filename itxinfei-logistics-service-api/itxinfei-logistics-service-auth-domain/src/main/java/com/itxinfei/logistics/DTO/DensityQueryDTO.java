package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 热力图聚合入参（《92》§SPEC-4.2）。
 *
 * <p>缓存 key 口径见 {@link #cacheKey()}（= 《92》§SPEC-3.3：
 * {type}_{startTime}_{endTime}_{gridSize}_{swLat}_{swLng}_{neLat}_{neLng}）。
 * 未传的 bbox 分量用空串占位，保证 key 唯一且可读。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
@Schema(description = "热力图聚合查询参数")
public class DensityQueryDTO {

    /** 支持的维度 */
    public static final String TYPE_TRUCK = "TRUCK";
    public static final String TYPE_ORDER = "ORDER";
    public static final String TYPE_ALARM = "ALARM";
    /** STOP 维度依赖 M7 的 iot_track_stay_point，表不存在时返回空数组（禁止假数据） */
    public static final String TYPE_STOP = "STOP";
    /** 村级末端密度（固定取 sys_org level=3 自提点，不按网格） */
    public static final String TYPE_TERMINAL = "TERMINAL";

    @Schema(description = "维度 TRUCK/ORDER/ALARM/STOP/TERMINAL")
    private String type;

    @Schema(description = "开始时间 yyyy-MM-dd HH:mm:ss（缺省近 7 天）")
    private String startTime;

    @Schema(description = "结束时间 yyyy-MM-dd HH:mm:ss（缺省当前）")
    private String endTime;

    @Schema(description = "网格边长（度）：2.0/1.0/0.5，缺省 1.0")
    private BigDecimal gridSize;

    @Schema(description = "bbox 西南角纬度（可空）")
    private BigDecimal swLat;

    @Schema(description = "bbox 西南角经度（可空）")
    private BigDecimal swLng;

    @Schema(description = "bbox 东北角纬度（可空）")
    private BigDecimal neLat;

    @Schema(description = "bbox 东北角经度（可空）")
    private BigDecimal neLng;

    /** 缓存 key：统一走 normalize() 之后调用，保证同参数同 key */
    public String cacheKey() {
        return type + "_" + emptyIfNull(startTime) + "_" + emptyIfNull(endTime) + "_"
                + gridSize.stripTrailingZeros().toPlainString() + "_"
                + emptyIfNull(swLat) + "_" + emptyIfNull(swLng) + "_"
                + emptyIfNull(neLat) + "_" + emptyIfNull(neLng);
    }

    /**
     * 归一化：补齐默认值、规整 gridSize 精度，供 SQL 与缓存 key 使用。
     *
     * @param defaultStart 缺省开始时间（服务层传入，如近 7 天）
     * @param defaultEnd   缺省结束时间（服务层传入，如当前时间）
     */
    public void normalize(String defaultStart, String defaultEnd) {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("热力图维度 type 必填（TRUCK/ORDER/ALARM/STOP/TERMINAL）");
        }
        type = type.trim().toUpperCase();
        if (startTime == null || startTime.isBlank()) {
            startTime = defaultStart;
        }
        if (endTime == null || endTime.isBlank()) {
            endTime = defaultEnd;
        }
        if (gridSize == null) {
            gridSize = new BigDecimal("1.0");
        }
        gridSize = gridSize.setScale(2, RoundingMode.HALF_UP);
        if (gridSize.signum() <= 0) {
            throw new IllegalArgumentException("gridSize 必须大于 0（档位 2.0/1.0/0.5）");
        }
    }

    private static String emptyIfNull(Object v) {
        return v == null ? "" : String.valueOf(v);
    }
}
