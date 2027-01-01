package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.service.ITaskTransportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * RPT-06 车辆利用率（《79》卡 E ④）—— 只读聚合，不改任何运输任务写逻辑。
 *
 * <p>口径（逐字照《20》§5.7「空驶趟次率」）：
 * <b>空驶趟次率 = 空载趟次数 / 总趟次数</b>，数据源 {@code work_task_transport}，
 * {@code loading_status=1} 为空载（真值见实体注释：1空载/2半载/3满载），
 * 统计范围限定 {@code status IN (1,2,4)}（待执行/进行中/已完成；3 待确认也算在途，5 已取消不计）。</p>
 *
 * <p>算不出的部分诚实留白：
 * <ul>
 *   <li>有效运营里程：{@code work_task_transport} 无 GPS 里程字段，{@code iot_truck_location} 轨迹质量未达标，
 *       本期返回"未采集"，不进验收闸口（卡原文允许）；</li>
 *   <li>维修频次：在 base 侧按 {@code base_truck_maintenance} 统计，由 web-manager 合并时拼装。</li>
 * </ul></p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("work/truck-utilization")
@Tag(name = "车辆利用率报表")
public class TruckUtilizationController {

    /** 计入统计的任务状态：1 待执行 / 2 进行中 / 4 已完成（3 待确认在途也算，5 已取消剔除） */
    private static final List<Integer> COUNTED_STATUS = List.of(1, 2, 3, 4);
    /** 空载 */
    private static final int LOADING_EMPTY = 1;

    @Autowired
    private ITaskTransportService taskTransportService;

    /**
     * 按车辆聚合趟次与空驶趟次率。
     *
     * @param startDate 起（含），按任务创建时间过滤，可空（空则不设下界）
     * @param endDate   止（含），可空（空则取今天 23:59:59）
     * @return { rows:[{truckId,totalTrips,emptyTrips,emptyRate}], total:{...}, mileage:null, scopeNote }
     */
    @Operation(summary = "车辆利用率（趟次/空驶趟次率）")
    @GetMapping("/report")
    public Result report(
            @RequestParam(value = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(value = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        LocalDateTime from = startDate == null ? null : startDate.atStartOfDay();
        LocalDateTime to = endDate == null ? LocalDate.now().atTime(23, 59, 59) : endDate.atTime(23, 59, 59);

        List<TaskTransport> tasks = taskTransportService.list(new LambdaQueryWrapper<TaskTransport>()
                .in(TaskTransport::getStatus, COUNTED_STATUS)
                .isNotNull(TaskTransport::getTruckId)
                .ge(from != null, TaskTransport::getCreateTime, from)
                .le(TaskTransport::getCreateTime, to));

        Map<Long, List<TaskTransport>> byTruck = tasks.stream()
                .filter(t -> t.getTruckId() != null)
                .collect(Collectors.groupingBy(TaskTransport::getTruckId, LinkedHashMap::new, Collectors.toList()));

        int totalTrips = 0;
        int totalEmpty = 0;
        List<Map<String, Object>> rows = new ArrayList<>(byTruck.size());
        for (Map.Entry<Long, List<TaskTransport>> entry : byTruck.entrySet()) {
            int trips = entry.getValue().size();
            int empty = (int) entry.getValue().stream()
                    .filter(t -> t.getLoadingStatus() != null && t.getLoadingStatus() == LOADING_EMPTY)
                    .count();
            totalTrips += trips;
            totalEmpty += empty;

            Map<String, Object> row = new HashMap<>();
            row.put("truckId", entry.getKey());
            row.put("totalTrips", trips);
            row.put("emptyTrips", empty);
            row.put("emptyRate", rate(empty, trips));
            // 里程无数据源，明确返回 null，由前端显示"未采集"（禁止用 0 冒充）
            row.put("mileage", null);
            rows.add(row);
        }
        // 空驶率高的排前：最该被优化的车放最上面
        rows.sort(Comparator.comparing((Map<String, Object> r) -> (BigDecimal) r.get("emptyRate"),
                Comparator.nullsLast(Comparator.reverseOrder())));

        Map<String, Object> total = new HashMap<>();
        total.put("truckCount", rows.size());
        total.put("totalTrips", totalTrips);
        total.put("emptyTrips", totalEmpty);
        total.put("emptyRate", rate(totalEmpty, totalTrips));

        Map<String, Object> vo = new HashMap<>();
        vo.put("rows", rows);
        vo.put("total", total);
        vo.put("mileage", null);
        vo.put("collected", !tasks.isEmpty());
        vo.put("scopeNote", "空驶趟次率 = 空载趟次 ÷ 总趟次；空载取 loading_status=1；"
                + "统计范围 status ∈ {待执行,进行中,待确认,已完成}，已取消不计。"
                + "有效运营里程本轮未采集（无 GPS 里程字段），不做为验收依据。");
        return Result.ok(vo);
    }

    /** 比率，分母为 0 返回 null（页面显示"未采集"而非 0） */
    private BigDecimal rate(int numerator, int denominator) {
        if (denominator == 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP);
    }
}
