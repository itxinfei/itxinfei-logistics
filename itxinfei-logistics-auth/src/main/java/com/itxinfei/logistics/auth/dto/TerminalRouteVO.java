package com.itxinfei.logistics.auth.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 末端路线快照出参（《109》§4.4 返回体，《110》§2.5 离线包）。
 *
 * <p>字段口径来自《109》：{@code points} 为排好序的落点序列（seq 升序），
 * {@code algorithm} / {@code adjusted} 区分系统自动与人工微调。
 * {@code estimatedDurationSec} 《109》在生成时按均速折算写入；本批为读接口骨架，
 * 表内未存该列，恒为 null，由《109》生成快照时补。</p>
 */
@Data
public class TerminalRouteVO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "快照日期")
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate date;

    @Schema(description = "起点镇网点ID")
    private Long stationId;

    @Schema(description = "执行快递员ID")
    private Long courierId;

    @Schema(description = "路线落点（按 seq 升序）")
    private List<Point> points;

    @Schema(description = "总里程（米）")
    private Integer totalMeters;

    @Schema(description = "预计耗时（秒）；表内未存，待《109》生成时写入，当前恒为 null")
    private Integer estimatedDurationSec;

    @Schema(description = "算法：1=贪心 2=贪心+2opt 3=分治")
    private Integer algorithm;

    @Schema(description = "0=系统自动生成 1=人工微调过")
    private Integer adjusted;

    @Schema(description = "快照生成时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime generatedAt;

    /**
     * 路线落点。
     */
    @Data
    public static class Point implements Serializable {

        private static final long serialVersionUID = 1L;

        @Schema(description = "顺序号（从 1 开始）")
        private Integer seq;

        @Schema(description = "订单ID")
        private Long orderId;

        @Schema(description = "纬度")
        private Double lat;

        @Schema(description = "经度")
        private Double lng;
    }
}
