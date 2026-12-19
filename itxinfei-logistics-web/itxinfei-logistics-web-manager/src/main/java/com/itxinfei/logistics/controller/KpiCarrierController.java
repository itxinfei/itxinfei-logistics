package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.carrier.CarrierKpiDto;
import com.itxinfei.logistics.feign.CarrierPayableFeign;
import com.itxinfei.logistics.feign.DriverKpiFeign;
import com.itxinfei.logistics.feign.ExceptionClaimFeign;
import com.itxinfei.logistics.feign.carrier.CarrierKpiFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 承运商绩效（《79》卡 F ②）—— 管理端聚合在 web-manager，快照落 base。
 *
 * <p><b>为什么在这里聚合</b>：承运商归属要同时用到
 * oms 的应付（哪张任务付给哪个承运商）、work 的任务时间（准时与否）、
 * oms 的理赔（责任方=承运商的赔付）。三个域互相调用会形成环，
 * 放在聚合层按"应付明细为主键"在内存 join，最省且口径只有一份。</p>
 *
 * <p><b>口径</b>
 * <ul>
 *   <li>趟次：该月应付行数（一行 = 一张干线任务付给一家承运商）；</li>
 *   <li>准时：这些任务的 {@code actual_arrival_time ≤ plan_arrival_time}；</li>
 *   <li>异常/赔付：责任方=承运商且已定责的理赔，经
 *       {@code 理赔运单 id → 任务 → 应付 → 承运商} 归因；</li>
 *   <li>±2σ：准时率相对本月全部承运商分布，样本 &lt; 3 或 σ=0 不标记。</li>
 * </ul></p>
 *
 * @author itxinfei
 * @since 2026-12-15
 */
@Slf4j
@RestController
@RequestMapping("kpi/carrier")
@RequiredArgsConstructor
@Tag(name = "承运商绩效")
public class KpiCarrierController {

    /** 理赔责任方：承运商 */
    private static final String PARTY_CARRIER = "CARRIER";
    /** 至少这么多承运商才做 σ 判定 */
    private static final int MIN_SIGMA_SAMPLES = 3;

    private final CarrierPayableFeign carrierPayableFeign;
    private final DriverKpiFeign driverKpiFeign;
    private final ExceptionClaimFeign exceptionClaimFeign;
    private final CarrierKpiFeign carrierKpiFeign;

    /** ±σ 阈值，外部化（与司机绩效同一配置项，避免两套松紧） */
    @Value("${kpi.sigma-threshold:2}")
    private double sigmaThreshold;

    @Operation(summary = "按月重算承运商绩效（聚合后落 base 快照）")
    @PostMapping("/rebuild")
    @SaCheckPermission("kpi:carrier:rebuild")
    public Result rebuild(@RequestParam(value = "month", required = false) String month) {
        YearMonth ym;
        try {
            ym = StringUtils.isBlank(month) ? YearMonth.now() : YearMonth.parse(month.trim());
        } catch (Exception e) {
            return Result.error(400, "月份格式应为 yyyy-MM");
        }
        String statMonth = ym.toString();

        List<Map<String, Object>> payables = dataList(carrierPayableFeign.monthDetail(statMonth));
        if (payables.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("month", statMonth);
            empty.put("carrierCount", 0);
            empty.put("rows", new ArrayList<>());
            empty.put("scopeNote", "本月没有外协承运商应付记录（承运商趟次以应付行为准），无数据可归集。");
            return Result.ok(empty);
        }

        // 任务 id 集合 → work 侧取计划/实际到达时间与所属运单
        List<Long> taskIds = new ArrayList<>();
        for (Map<String, Object> payable : payables) {
            Long taskId = toLong(payable.get("tranOrderId"));
            if (taskId != null) {
                taskIds.add(taskId);
            }
        }
        Map<Long, Map<String, Object>> timelinessByTask = new HashMap<>();
        if (!taskIds.isEmpty()) {
            for (Map<String, Object> row : dataList(driverKpiFeign.taskTimeliness(taskIds))) {
                Long taskId = toLong(row.get("taskId"));
                if (taskId != null) {
                    timelinessByTask.put(taskId, row);
                }
            }
        }

        // 承运商按任务聚：趟次、准时、晚到
        Map<Long, int[]> counter = new LinkedHashMap<>();
        Map<Long, Long> carrierByTask = new HashMap<>();
        Map<Long, Long> carrierByTransportOrder = new HashMap<>();
        for (Map<String, Object> payable : payables) {
            Long carrierId = toLong(payable.get("carrierId"));
            Long taskId = toLong(payable.get("tranOrderId"));
            if (carrierId == null) {
                continue;
            }
            int[] c = counter.computeIfAbsent(carrierId, k -> new int[4]);
            c[0]++;
            if (taskId != null) {
                carrierByTask.putIfAbsent(taskId, carrierId);
                Map<String, Object> time = timelinessByTask.get(taskId);
                if (time != null) {
                    Long transportOrderId = toLong(time.get("transportOrderId"));
                    if (transportOrderId != null) {
                        // 一张运单多段运输时，承运商归属取第一段（绩效归因够用，明细仍可回查）
                        carrierByTransportOrder.putIfAbsent(transportOrderId, carrierId);
                    }
                    if (isOnTime(time)) {
                        c[1]++;
                    } else if (time.get("actualArrivalTime") != null && time.get("planArrivalTime") != null) {
                        c[2]++;
                    }
                }
            }
        }

        // 理赔归因：责任方=承运商，按运单 id 反查承运商
        Map<Long, BigDecimal> claimAmountByCarrier = new HashMap<>();
        for (Map<String, Object> claim : dataList(exceptionClaimFeign.monthDetail(statMonth, List.of(PARTY_CARRIER)))) {
            Long transportOrderId = toLong(claim.get("tranOrderId"));
            if (transportOrderId == null) {
                continue;
            }
            Long carrierId = carrierByTransportOrder.get(transportOrderId);
            if (carrierId == null) {
                continue;
            }
            int[] c = counter.computeIfAbsent(carrierId, k -> new int[4]);
            c[3]++;
            claimAmountByCarrier.merge(carrierId, toDecimal(claim.get("compensateAmount")), BigDecimal::add);
        }

        List<CarrierKpiDto> rows = new ArrayList<>(counter.size());
        for (Map.Entry<Long, int[]> entry : counter.entrySet()) {
            int[] c = entry.getValue();
            CarrierKpiDto dto = new CarrierKpiDto();
            dto.setStatMonth(statMonth);
            dto.setCarrierId(entry.getKey());
            dto.setTaskCount(c[0]);
            dto.setOnTimeCount(c[1]);
            dto.setLateCount(c[2]);
            dto.setOnTimeRate(rate(c[1], c[0]));
            dto.setExceptionCount(c[3]);
            dto.setExceptionRate(rate(c[3], c[0]));
            dto.setClaimAmount(claimAmountByCarrier.getOrDefault(entry.getKey(), BigDecimal.ZERO));
            dto.setSigmaFlag(0);
            rows.add(dto);
        }

        SigmaStat sigma = computeSigma(rows);
        for (CarrierKpiDto row : rows) {
            if (sigma.applicable && row.getOnTimeRate() != null) {
                BigDecimal z = sigma.z(row.getOnTimeRate());
                row.setSigmaZ(z);
                if (z.abs().doubleValue() > sigmaThreshold) {
                    row.setSigmaFlag(z.signum() > 0 ? 1 : 2);
                }
            }
        }

        Result saved = carrierKpiFeign.batch(rows, RequestContext.getUserId());
        if (isFailed(saved)) {
            log.warn("[承运商绩效] 快照写入 base 失败: month={}, resp={}", statMonth, saved);
            return Result.error(500, "统计完成但快照写入失败，请稍后重试");
        }

        rows.sort(Comparator.comparing(CarrierKpiDto::getTaskCount, Comparator.nullsLast(Comparator.reverseOrder())));
        Map<String, Object> sigmaVo = new LinkedHashMap<>();
        sigmaVo.put("mean", sigma.applicable ? sigma.mean : null);
        sigmaVo.put("std", sigma.applicable ? sigma.std : null);
        sigmaVo.put("samples", sigma.samples);
        sigmaVo.put("threshold", BigDecimal.valueOf(sigmaThreshold));

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("month", statMonth);
        vo.put("carrierCount", rows.size());
        vo.put("sigma", sigmaVo);
        vo.put("rows", rows);
        vo.put("scopeNote", "趟次 = 本月应付行数（一行 = 一张干线任务付给一家承运商）；准时按任务计划/实际到达比较；"
                + "异常只含责任方=承运商且已定责的理赔；±" + sigmaThreshold + "σ 仅提示，不参与扣罚。");
        return Result.ok(vo);
    }

    @Operation(summary = "承运商绩效列表（读 base 快照）")
    @GetMapping("/page")
    @SaCheckPermission("kpi:carrier:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "month", required = false) String month,
                       @RequestParam(value = "carrierId", required = false) Long carrierId) {
        return carrierKpiFeign.page(page, pageSize, month, carrierId);
    }

    // ==================== 内部工具 ====================

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> dataList(Result result) {
        if (result == null) {
            return new ArrayList<>();
        }
        Object data = result.get("data");
        if (data instanceof List) {
            return (List<Map<String, Object>>) data;
        }
        return new ArrayList<>();
    }

    /** Feign 返回的 Result.code 非 0 即失败；拿不到 code 也算失败，避免把降级响应当成功 */
    private boolean isFailed(Result result) {
        if (result == null) {
            return true;
        }
        Object code = result.get("code");
        return !(code instanceof Number) || ((Number) code).intValue() != 0;
    }

    private boolean isOnTime(Map<String, Object> row) {
        Object plan = row.get("planArrivalTime");
        Object actual = row.get("actualArrivalTime");
        if (plan == null || actual == null) {
            return false;
        }
        String planText = String.valueOf(plan).replace('T', ' ');
        String actualText = String.valueOf(actual).replace('T', ' ');
        return actualText.compareTo(planText) <= 0;
    }

    private BigDecimal rate(int numerator, int denominator) {
        if (denominator == 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator * 100.0 / denominator).setScale(2, RoundingMode.HALF_UP);
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private BigDecimal toDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private SigmaStat computeSigma(List<CarrierKpiDto> rows) {
        List<BigDecimal> samples = new ArrayList<>();
        for (CarrierKpiDto row : rows) {
            if (row.getOnTimeRate() != null) {
                samples.add(row.getOnTimeRate());
            }
        }
        SigmaStat stat = new SigmaStat();
        stat.samples = samples.size();
        if (samples.size() < MIN_SIGMA_SAMPLES) {
            return stat;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal v : samples) {
            sum = sum.add(v);
        }
        BigDecimal mean = sum.divide(BigDecimal.valueOf(samples.size()), 4, RoundingMode.HALF_UP);
        BigDecimal varianceSum = BigDecimal.ZERO;
        for (BigDecimal v : samples) {
            varianceSum = varianceSum.add(v.subtract(mean).pow(2));
        }
        double std = Math.sqrt(varianceSum
                .divide(BigDecimal.valueOf(samples.size()), 8, RoundingMode.HALF_UP).doubleValue());
        if (std <= 0.0000001) {
            return stat;
        }
        stat.mean = mean;
        stat.std = BigDecimal.valueOf(std).setScale(4, RoundingMode.HALF_UP);
        stat.stdValue = std;
        stat.applicable = true;
        return stat;
    }

    /** σ 统计：样本不足或 σ=0 时 applicable=false，不产生标记 */
    private static final class SigmaStat {
        private boolean applicable;
        private int samples;
        private BigDecimal mean;
        private BigDecimal std;
        private double stdValue;

        private BigDecimal z(BigDecimal value) {
            return BigDecimal.valueOf(value.subtract(mean).doubleValue() / stdValue)
                    .setScale(2, RoundingMode.HALF_UP);
        }
    }
}
