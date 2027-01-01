package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 热力桶下钻入参（《92》§SPEC-4.2）。
 *
 * <p>bbox 为网格外接框 [swLat, swLng, neLat, neLng]；limit 缺省 10、上限 50。
 * 时间范围为可选增强（ORDER/ALARM/TERMINAL 计数口径），不传则不限时间。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
@Schema(description = "热力桶下钻查询参数")
public class DensityDrilldownQueryDTO {

    public static final String TYPE_TRUCK = "TRUCK";
    public static final String TYPE_ORDER = "ORDER";
    public static final String TYPE_ALARM = "ALARM";
    public static final String TYPE_TERMINAL = "TERMINAL";

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;

    @Schema(description = "维度 TRUCK/ORDER/ALARM/TERMINAL")
    private String type;

    @Schema(description = "西南角纬度")
    private BigDecimal swLat;

    @Schema(description = "西南角经度")
    private BigDecimal swLng;

    @Schema(description = "东北角纬度")
    private BigDecimal neLat;

    @Schema(description = "东北角经度")
    private BigDecimal neLng;

    @Schema(description = "返回条数，缺省 10，上限 50")
    private Integer limit;

    @Schema(description = "开始时间（可选，yyyy-MM-dd HH:mm:ss）")
    private String startTime;

    @Schema(description = "结束时间（可选，yyyy-MM-dd HH:mm:ss）")
    private String endTime;

    /** 缓存 key：含全部影响结果的参数 */
    public String cacheKey() {
        return "drill_" + emptyIfNull(type) + "_" + emptyIfNull(swLat) + "_" + emptyIfNull(swLng)
                + "_" + emptyIfNull(neLat) + "_" + emptyIfNull(neLng) + "_" + normalizedLimit()
                + "_" + emptyIfNull(startTime) + "_" + emptyIfNull(endTime);
    }

    /** 归一化：校验必填与 limit 上下限 */
    public void normalize() {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("下钻维度 type 必填（TRUCK/ORDER/ALARM/TERMINAL）");
        }
        type = type.trim().toUpperCase();
        if (swLat == null || swLng == null || neLat == null || neLng == null) {
            throw new IllegalArgumentException("下钻 bbox 四个分量必填（swLat/swLng/neLat/neLng）");
        }
        if (limit == null || limit <= 0) {
            limit = DEFAULT_LIMIT;
        }
        if (limit > MAX_LIMIT) {
            limit = MAX_LIMIT;
        }
    }

    private int normalizedLimit() {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private static String emptyIfNull(Object v) {
        return v == null ? "" : String.valueOf(v);
    }
}
