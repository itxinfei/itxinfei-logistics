package com.itxinfei.logistics.task;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.itxinfei.logistics.common.gps.StayContextSelector;
import com.itxinfei.logistics.common.gps.StayPointCandidate;
import com.itxinfei.logistics.common.gps.StayTypeClassifier;
import com.itxinfei.logistics.support.track.WorkStayLoadContextClient;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 轨迹停留点夜间回填 Job（《93》§SPEC-3.1「夜间归档补全」/ P0）。
 *
 * <p><b>为什么需要它</b>：在线识别走 GPS 消费链路，一旦 MQ 抖动漏点、GPS 漂移把停留切成两段，
 * 停留就永远进不了库。本 Job 在凌晨对目标日（缺省昨天）的轨迹做一次离线重算，
 * 用与线上完全一致的判定口径（窗口点数 / 时长阈值 / 位移容差）把漏掉的停留补回来。</p>
 *
 * <p><b>口径订正</b>：规格 §SPEC-3.1 说「扫描 iot_truck_location_archive 历史表」，与实际不符——
 * 归档表只存早于保留期（默认 6 个月）的数据，昨天的轨迹必然还在热表。本 Job 扫
 * {@code iot_truck_location}；要补更早历史时再放开时间条件并联查归档表（本批不做）。</p>
 *
 * <p><b>幂等</b>：按唯一键 {@code (truck_id, start_time)} UPSERT，重复执行不产生重复行；
 * 已人工标注（{@code manual_override=1}）的行被 IF 守卫挡住，运营结论不被覆盖。</p>
 *
 * <p><b>扫描方式</b>：按车一次拉全天（缺省上限 {@value #MAX_POINTS_PER_TRUCK} 行），
 * 内存滑窗 + 重叠区间合并。为什么不分小时切片：同一次长停留会被小时边界切碎成多个
 * 不同 start_time 的行，与在线链路口径不一致；合并逻辑必须看到完整序列才能做对。
 * 单车 10s 上报一天约 8640 行，峰值内存完全可接受。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class StayPointArchiverTask {

    /** 单车单日拉取上限（正常约 8640 行；超上限说明数据异常，截断并告警而不是 OOM） */
    private static final int MAX_POINTS_PER_TRUCK = 50_000;

    /** 一线上报的车辆故障告警码（netty AlarmTypeEnum.VEHICLE_BREAKDOWN） */
    private static final int ALARM_TYPE_VEHICLE_BREAKDOWN = 13;

    /** 业务类型：车辆（与 BusinessType.TRUCK 一致，避免 Job 引 netty 枚举） */
    private static final int BUSINESS_TYPE_TRUCK = 1;

    private static final String SQL_TRUCKS =
            "SELECT DISTINCT tenant_id, business_id FROM iot_truck_location "
                    + "WHERE business_type = ? AND report_time >= ? AND report_time < ? "
                    + "ORDER BY tenant_id, business_id";

    private static final String SQL_TRACE_ONE_TRUCK =
            "SELECT license_plate, longitude, latitude, report_time FROM iot_truck_location "
                    + "WHERE tenant_id = ? AND business_id = ? AND business_type = ? "
                    + "AND report_time >= ? AND report_time < ? "
                    + "ORDER BY report_time LIMIT " + MAX_POINTS_PER_TRUCK;

    private static final String SQL_FAULT_COUNT =
            "SELECT COUNT(*) FROM iot_alarm_record "
                    + "WHERE tenant_id = ? AND truck_id = ? AND alarm_type = ? "
                    + "AND alarm_time >= ? AND alarm_time <= ?";

    /**
     * UPSERT：唯一键 (truck_id, start_time) 冲突时刷新滚动字段；
     * manual_override=1 的人工标注行保持原值（IF 守卫）。
     */
    private static final String SQL_UPSERT = """
            INSERT INTO iot_track_stay_point
                (id, tenant_id, truck_id, plate, start_time, end_time, duration_seconds,
                 center_lat, center_lng, stay_type, related_order_id, related_station_id,
                 inference_rule, manual_override, deleted, create_time, update_time)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, 0, 0, NOW(), NOW())
            ON DUPLICATE KEY UPDATE
                end_time = IF(manual_override = 1, end_time, VALUES(end_time)),
                duration_seconds = IF(manual_override = 1, duration_seconds, VALUES(duration_seconds)),
                stay_type = IF(manual_override = 1, stay_type, VALUES(stay_type)),
                inference_rule = IF(manual_override = 1, inference_rule, VALUES(inference_rule)),
                center_lat = IF(manual_override = 1, center_lat, VALUES(center_lat)),
                center_lng = IF(manual_override = 1, center_lng, VALUES(center_lng)),
                -- 订单归属是增强项：只在「未被人工标注且此前为空」时补写，不覆盖既有值
                related_order_id = IF(manual_override = 1 OR related_order_id IS NOT NULL,
                        related_order_id, VALUES(related_order_id)),
                update_time = NOW()
            """;

    private final JdbcTemplate jdbcTemplate;

    /** 跨域上下文客户端（work 任务相位 + auth 网点覆盖）；查询失败降级为无上下文 */
    private final WorkStayLoadContextClient stayLoadContextClient;

    /** 回填开关：Job 在 dev 注册为停用态，代码侧同样默认关闭，启用需两边都开 */
    @Value("${itxinfei-logistics.track-stay.archiver-enabled:false}")
    private boolean archiverEnabled;

    /** 停留时长阈值（分钟），与线上 gps.alert.stay-threshold-minutes 缺省一致 */
    @Value("${itxinfei-logistics.track-stay.stay-threshold-minutes:30}")
    private int stayThresholdMinutes;

    /** 停留检测窗口（点数），与线上 gps.alert.stay-check-window 缺省一致 */
    @Value("${itxinfei-logistics.track-stay.stay-check-window:10}")
    private int stayCheckWindow;

    /** 停留位置漂移容差（度），与线上 gps.alert.stay-position-threshold 缺省一致 */
    @Value("${itxinfei-logistics.track-stay.stay-position-threshold:0.001}")
    private double stayPositionThreshold;

    public StayPointArchiverTask(JdbcTemplate jdbcTemplate,
                                 WorkStayLoadContextClient stayLoadContextClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.stayLoadContextClient = stayLoadContextClient;
    }

    @XxlJob("stayPointArchiverTask")
    public void runJob() {
        if (!archiverEnabled) {
            XxlJobHelper.log("[停留点回填] 开关未开启（itxinfei-logistics.track-stay.archiver-enabled=false），跳过");
            return;
        }
        LocalDate targetDate;
        try {
            String param = XxlJobHelper.getJobParam();
            targetDate = (param == null || param.isBlank()) ? LocalDate.now().minusDays(1)
                    : LocalDate.parse(param.trim());
        } catch (Exception e) {
            XxlJobHelper.handleFail("参数非法（应为 yyyy-MM-dd）：" + XxlJobHelper.getJobParam());
            return;
        }
        LocalDateTime dayStart = targetDate.atStartOfDay();
        LocalDateTime dayEnd = targetDate.plusDays(1).atStartOfDay();
        XxlJobHelper.log("[停留点回填] 目标日期={}，窗口={} 点，阈值={} 分钟", targetDate,
                stayCheckWindow, stayThresholdMinutes);

        int truckCount = 0;
        int written = 0;
        int failedTrucks = 0;
        try {
            List<long[]> trucks = loadTrucks(dayStart, dayEnd);
            for (long[] truck : trucks) {
                long tenantId = truck[0];
                long truckId = truck[1];
                truckCount++;
                try {
                    written += archiveOneTruck(tenantId, truckId, dayStart, dayEnd);
                } catch (Exception e) {
                    failedTrucks++;
                    log.warn("[停留点回填] 单车失败: tenantId={}, truckId={}, err={}",
                            tenantId, truckId, e.getMessage());
                }
            }
            XxlJobHelper.log("[停留点回填] 完成：车辆={}，写入={}，失败车辆={}", truckCount, written, failedTrucks);
        } catch (Exception e) {
            log.error("[停留点回填] Job 级失败", e);
            XxlJobHelper.handleFail("回填失败: " + e.getMessage());
        }
    }

    /** 逐车扫描并 UPSERT；返回本次写入条数 */
    private int archiveOneTruck(long tenantId, long truckId, LocalDateTime dayStart, LocalDateTime dayEnd) {
        List<TraceRow> trace = loadTrace(tenantId, truckId, dayStart, dayEnd);
        if (trace.size() < stayCheckWindow) {
            return 0;
        }
        List<StaySpan> spans = detectSpans(trace);
        if (spans.isEmpty()) {
            return 0;
        }
        // 一次性把全天窗口发给 work（请求数＝车辆数），避免逐停留打爆 work
        List<WorkStayLoadContextClient.WindowQuery> windows = new ArrayList<>(spans.size());
        for (StaySpan span : spans) {
            windows.add(new WorkStayLoadContextClient.WindowQuery(
                    span.start, span.end, span.centerLng, span.centerLat));
        }
        List<WorkStayLoadContextClient.WindowContext> contexts =
                stayLoadContextClient.fetch(tenantId, truckId, windows);
        if (contexts == null) {
            log.debug("[停留点回填] 跨域上下文不可用，本次按无上下文判定: tenantId={}, truckId={}",
                    tenantId, truckId);
        }
        int written = 0;
        for (int i = 0; i < spans.size(); i++) {
            StaySpan span = spans.get(i);
            WorkStayLoadContextClient.WindowContext context =
                    contexts == null || i >= contexts.size() ? null : contexts.get(i);
            try {
                writeSpan(tenantId, truckId, span, context);
                written++;
            } catch (Exception e) {
                log.warn("[停留点回填] 写入失败: tenantId={}, truckId={}, start={}, err={}",
                        tenantId, truckId, span.start, e.getMessage());
            }
        }
        return written;
    }

    /**
     * 滑窗识别 + 重叠合并：窗口首尾时间差超阈值且位移小于容差即命中，
     * 相邻命中窗口高度重叠，直接合并成一段（取最早 start、最晚 end）。
     */
    private List<StaySpan> detectSpans(List<TraceRow> trace) {
        List<StaySpan> hits = new ArrayList<>();
        for (int i = stayCheckWindow - 1; i < trace.size(); i++) {
            int from = i - stayCheckWindow + 1;
            TraceRow first = trace.get(from);
            TraceRow last = trace.get(i);
            long minutes = Duration.between(first.reportTime, last.reportTime).toMinutes();
            if (minutes <= stayThresholdMinutes) {
                continue;
            }
            if (Math.abs(last.longitude - first.longitude) >= stayPositionThreshold
                    || Math.abs(last.latitude - first.latitude) >= stayPositionThreshold) {
                continue;
            }
            double sumLng = 0;
            double sumLat = 0;
            for (int k = from; k <= i; k++) {
                sumLng += trace.get(k).longitude;
                sumLat += trace.get(k).latitude;
            }
            hits.add(new StaySpan(first.reportTime, last.reportTime,
                    sumLng / (i - from + 1), sumLat / (i - from + 1), first.licensePlate));
        }
        if (hits.isEmpty()) {
            return hits;
        }
        hits.sort(Comparator.comparing(span -> span.start));
        List<StaySpan> merged = new ArrayList<>();
        for (StaySpan hit : hits) {
            StaySpan previous = merged.get(merged.size() - 1);
            if (!hit.start.isAfter(previous.end)) {
                // 与上一段重叠/相接：扩展终点，中心不再细分（定性判定对几十米不敏感）
                if (hit.end.isAfter(previous.end)) {
                    previous.end = hit.end;
                }
            } else {
                merged.add(hit);
            }
        }
        return merged;
    }

    /** 写一条停留（UPSERT） */
    private void writeSpan(long tenantId, long truckId, StaySpan span,
                           WorkStayLoadContextClient.WindowContext context) {
        Long faultCount = jdbcTemplate.queryForObject(SQL_FAULT_COUNT, Long.class,
                tenantId, truckId, ALARM_TYPE_VEHICLE_BREAKDOWN, span.start, span.end);
        int faults = faultCount == null ? 0 : faultCount.intValue();
        int durationSeconds = (int) Math.max(0L, Duration.between(span.start, span.end).getSeconds());
        StayPointCandidate candidate = new StayPointCandidate(
                String.valueOf(truckId), span.plate == null ? "" : span.plate,
                span.start, span.end, span.centerLng, span.centerLat, faults);
        // 与在线识别同一口径：候选选最近的，覆盖标记来自 work 代查的 auth 网点坐标；
        // 订单号取同一条最近候选（M7 收尾），写进 related_order_id 供按订单检索
        StayTypeClassifier.LoadContext load = context == null ? null
                : StayContextSelector.select(context.candidates(), span.centerLng, span.centerLat);
        StayTypeClassifier.StationContext station = context == null ? null
                : new StayTypeClassifier.StationContext(context.nearStation());
        StayTypeClassifier.Result result = StayTypeClassifier.classify(candidate, load, station);
        String orderNo = context == null ? null
                : StayContextSelector.selectOrderNo(context.candidates(), span.centerLng, span.centerLat);
        jdbcTemplate.update(SQL_UPSERT,
                IdWorker.getId(), tenantId, String.valueOf(truckId), span.plate == null ? "" : span.plate,
                span.start, span.end, durationSeconds,
                span.centerLat, span.centerLng, result.type().name(), orderNo, result.ruleCode());
    }

    /** 目标日内有轨迹的车辆清单（tenantId + truckId） */
    private List<long[]> loadTrucks(LocalDateTime dayStart, LocalDateTime dayEnd) {
        List<long[]> trucks = new ArrayList<>();
        jdbcTemplate.query(SQL_TRUCKS, rs -> {
            trucks.add(new long[]{rs.getLong("tenant_id"), rs.getLong("business_id")});
        }, BUSINESS_TYPE_TRUCK, dayStart, dayEnd);
        return trucks;
    }

    /** 单车目标日全部轨迹（升序） */
    private List<TraceRow> loadTrace(long tenantId, long truckId, LocalDateTime dayStart, LocalDateTime dayEnd) {
        List<TraceRow> rows = new ArrayList<>();
        jdbcTemplate.query(SQL_TRACE_ONE_TRUCK, rs -> {
            rows.add(new TraceRow(rs.getString("license_plate"),
                    rs.getDouble("longitude"), rs.getDouble("latitude"),
                    rs.getObject("report_time", LocalDateTime.class)));
        }, tenantId, truckId, BUSINESS_TYPE_TRUCK, dayStart, dayEnd);
        return rows;
    }

    /** 轨迹行（Job 内部结构，不引 netty 实体） */
    private record TraceRow(String licensePlate, double longitude, double latitude, LocalDateTime reportTime) {
    }

    /** 一段合并后的停留区间 */
    private static final class StaySpan {
        private final LocalDateTime start;
        private LocalDateTime end;
        private final double centerLng;
        private final double centerLat;
        private final String plate;

        private StaySpan(LocalDateTime start, LocalDateTime end,
                         double centerLng, double centerLat, String plate) {
            this.start = start;
            this.end = end;
            this.centerLng = centerLng;
            this.centerLat = centerLat;
            this.plate = plate;
        }
    }
}
