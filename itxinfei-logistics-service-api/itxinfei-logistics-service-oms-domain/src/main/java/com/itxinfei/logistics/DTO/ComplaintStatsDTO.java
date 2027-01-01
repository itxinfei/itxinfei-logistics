package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 客服工单统计报表（《86》§SPEC-5.1，Q-X64 落地）。
 *
 * <p>指标与口径（字段名一律对齐实体实际列名，文档旧称已订正）：
 * <ul>
 *   <li>月度趋势/投诉总量：按 {@code create_time} 归月；</li>
 *   <li>闭环率 = 区间内 {@code CLOSED(5)} / 区间内新建总量（{@code REJECTED(6)} 不计入闭环）；</li>
 *   <li>处理时长 P50/P95：{@code resolve_time - create_time}（分钟），仅取已关闭工单；</li>
 *   <li>责任方分布：按 {@code fault_direction} 分组（文档旧称 responsible_party）；</li>
 *   <li>超期未处理：{@code deadline < now} 且状态属未结态 1~4
 *       （与 {@code ComplaintStatus#OPEN_CODES}、SLA 扫描同口径；2026-12-26 拍板，见《133》§6.11）。</li>
 * </ul></p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Data
public class ComplaintStatsDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 统计起始月 yyyy-MM（含） */
    private String fromMonth;

    /** 统计结束月 yyyy-MM（含） */
    private String toMonth;

    /** 区间内新建工单量 */
    private Long totalCreated = 0L;

    /** 区间内已关闭工单量（CLOSED=5） */
    private Long closedCount = 0L;

    /** 闭环率（%，1 位小数）；无新建时 0，避免除零 */
    private BigDecimal closedRate = BigDecimal.ZERO;

    /** 处理时长 P50（分钟，已关闭工单） */
    private Long handleMinutesP50;

    /** 处理时长 P95（分钟，已关闭工单） */
    private Long handleMinutesP95;

    /** 责任方分布（占比，%） */
    private List<PartyRatio> responsiblePartyDist = new ArrayList<>();

    /** 月度趋势（升序） */
    private List<MonthTrend> monthlyTrend = new ArrayList<>();

    /** 超期未处理数（deadline 已过且未结，状态 1~4） */
    private Long overdueUnprocessed = 0L;

    /**
     * 责任方占比行
     */
    @Data
    public static class PartyRatio implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 责任方枚举名（DRIVER/COURIER/STATION/CARRIER/CUSTOMER），未定为 null */
        private String party;

        /** 数量 */
        private Long count = 0L;

        /** 占比（%，1 位小数） */
        private BigDecimal ratio = BigDecimal.ZERO;
    }

    /**
     * 月度趋势行
     */
    @Data
    public static class MonthTrend implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 月份 yyyy-MM */
        private String month;

        /** 当月新建量 */
        private Long created = 0L;

        /** 当月关闭量（按 resolve_time 归月） */
        private Long closed = 0L;
    }
}
