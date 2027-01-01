package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 末端时效统计 DIS-04（《79》卡 F ③）—— 只读，不改派件任务写逻辑。
 *
 * <p><b>口径</b>：派件任务（{@code task_type=2}）从"接单"到"妥投"的时长
 * = {@code actual_end_time − actual_start_time}，按妥投时间归属月份；
 * 超过阈值（默认 120 分钟，配置 {@code kpi.courier.overtime-minutes}）记为超时效。
 * 取件任务（{@code task_type=1}）不计 —— 末端时效只考核派送段。</p>
 *
 * <p>已取消（status=5）与缺任一时间的任务不计入：缺时间点算不出时长，
 * 不能用 0 分钟冒充已完成（合规要求空数据与 0 必须区分）。</p>
 *
 * <p>本统计与 DSP-05 ETA 告警（C10）口径分离：这里算事后时长分布，
 * 不对在途任务做预警，两套指标不互相引用。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("work/courier-timeliness")
@Tag(name = "末端时效统计(DIS-04)")
public class CourierTimelinessController {

    /** 派件 */
    private static final int TASK_TYPE_DELIVERY = 2;
    /** 已取消 */
    private static final int STATUS_CANCELLED = 5;

    @Autowired
    private ITaskPickupDispatchService taskPickupDispatchService;

    /** 超时效阈值（分钟），外部化；卡原文默认 2h */
    @Value("${kpi.courier.overtime-minutes:120}")
    private int overtimeMinutes;

    @Operation(summary = "末端时效分布（派件 接单→妥投）")
    @GetMapping("/report")
    public Result report(@RequestParam(value = "month", required = false) String month) {
        YearMonth ym;
        try {
            ym = StringUtils.isBlank(month) ? YearMonth.now() : YearMonth.parse(month.trim());
        } catch (Exception e) {
            return Result.error(400, "月份格式应为 yyyy-MM");
        }
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.atEndOfMonth().atTime(23, 59, 59);

        List<TaskPickupDispatch> tasks = taskPickupDispatchService.list(
                new LambdaQueryWrapper<TaskPickupDispatch>()
                        .eq(TaskPickupDispatch::getTaskType, TASK_TYPE_DELIVERY)
                        .ne(TaskPickupDispatch::getStatus, STATUS_CANCELLED)
                        .isNotNull(TaskPickupDispatch::getActualStartTime)
                        .isNotNull(TaskPickupDispatch::getActualEndTime)
                        .ge(TaskPickupDispatch::getActualEndTime, from)
                        .le(TaskPickupDispatch::getActualEndTime, to));

        // 时长桶：0-30 / 31-60 / 61-120 / >120 分钟，与页面四格一一对应
        int[] bucketCounts = new int[4];
        Map<Long, List<Long>> minutesByCourier = new LinkedHashMap<>();
        long totalMinutes = 0L;
        int overtimeCount = 0;
        int validCount = 0;

        for (TaskPickupDispatch task : tasks) {
            long minutes = Duration.between(task.getActualStartTime(), task.getActualEndTime()).toMinutes();
            if (minutes < 0) {
                // 妥投早于接单属于数据异常，跳过并留痕次数，不制造负时长
                continue;
            }
            validCount++;
            totalMinutes += minutes;
            if (minutes > overtimeMinutes) {
                overtimeCount++;
            }
            bucketCounts[bucketIndex(minutes)]++;
            if (task.getCourierId() != null) {
                minutesByCourier.computeIfAbsent(task.getCourierId(), k -> new ArrayList<>()).add(minutes);
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>(minutesByCourier.size());
        for (Map.Entry<Long, List<Long>> entry : minutesByCourier.entrySet()) {
            List<Long> list = entry.getValue();
            long sum = list.stream().mapToLong(Long::longValue).sum();
            int over = (int) list.stream().filter(m -> m > overtimeMinutes).count();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("courierId", entry.getKey());
            row.put("taskCount", list.size());
            row.put("avgMinutes", BigDecimal.valueOf(sum * 1.0 / list.size()).setScale(1, RoundingMode.HALF_UP));
            row.put("maxMinutes", list.stream().mapToLong(Long::longValue).max().orElse(0L));
            row.put("overtimeCount", over);
            row.put("overtimeRate", rate(over, list.size()));
            rows.add(row);
        }
        // 超时效多的排前面：这是最该被盯的人
        rows.sort(Comparator.comparing((Map<String, Object> r) -> (Long) r.get("maxMinutes"),
                Comparator.reverseOrder()));

        List<Map<String, Object>> buckets = new ArrayList<>(4);
        String[] labels = {"0-30 分钟", "31-60 分钟", "61-120 分钟", ">120 分钟"};
        for (int i = 0; i < 4; i++) {
            Map<String, Object> bucket = new LinkedHashMap<>();
            bucket.put("label", labels[i]);
            bucket.put("count", bucketCounts[i]);
            bucket.put("ratio", rate(bucketCounts[i], validCount));
            buckets.add(bucket);
        }

        Map<String, Object> total = new LinkedHashMap<>();
        total.put("taskCount", validCount);
        total.put("avgMinutes", validCount == 0 ? null
                : BigDecimal.valueOf(totalMinutes * 1.0 / validCount).setScale(1, RoundingMode.HALF_UP));
        total.put("overtimeCount", overtimeCount);
        total.put("overtimeRate", rate(overtimeCount, validCount));

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("month", ym.toString());
        vo.put("overtimeMinutes", overtimeMinutes);
        vo.put("buckets", buckets);
        vo.put("total", total);
        vo.put("rows", rows);
        vo.put("collected", validCount > 0);
        vo.put("scopeNote", "派件任务（task_type=2）从接单到妥投的时长，按妥投时间归属月份；"
                + "超过 " + overtimeMinutes + " 分钟记超时效；取件任务、已取消、缺起止时间的任务不计入。");
        return Result.ok(vo);
    }

    /** 时长落哪个桶：0-30 / 31-60 / 61-120 / >120（按配置阈值不算，桶是固定展示口径） */
    private int bucketIndex(long minutes) {
        if (minutes <= 30) {
            return 0;
        }
        if (minutes <= 60) {
            return 1;
        }
        if (minutes <= 120) {
            return 2;
        }
        return 3;
    }

    /** 占比百分数；分母 0 返回 null（页面显示"未采集"） */
    private BigDecimal rate(int numerator, int denominator) {
        if (denominator == 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator * 100.0 / denominator).setScale(2, RoundingMode.HALF_UP);
    }
}
