package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.DriverKpiMonth;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.feign.ComplaintFeign;
import com.itxinfei.logistics.feign.ExceptionClaimFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.mapper.DriverKpiMonthMapper;
import com.itxinfei.logistics.service.IDriverJobService;
import com.itxinfei.logistics.service.IDriverKpiService;
import com.itxinfei.logistics.service.ITaskTransportService;
import com.itxinfei.logistics.service.ITransportOrderTaskService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 司机月度绩效实现（《79》卡 F ①）。
 *
 * <p><b>取数与口径</b></p>
 * <ul>
 *   <li>底座 {@code work_driver_job}：一行 = 一个司机的一趟作业。归属月份按 <b>create_time</b>
 *       （作业创建即确定归属，跨月到达不改变归属，避免月边界反复调整历史数据）。</li>
 *   <li>作废（status=5）不计入任何指标 —— 作废作业不是司机干出来的活。</li>
 *   <li>准时率分母只含"有实际到达时间"的作业：待执行/进行中的作业没到达就谈不上准时，
 *       摊进分母等于用未完成惩罚司机，分母为 0 时返回 null（页面显示"未采集"，禁止写 0）。</li>
 *   <li>异常/赔付：取 oms 理赔中责任方为 DRIVER 且已定责的记录，按
 *       {@code 理赔运单 → work_transport_order_task → 运输任务 → 司机作业} 归因到司机。</li>
 * </ul>
 *
 * <p><b>±2σ 标记</b>：只看准时率，样本 ≥ 3 且总体标准差 &gt; 0 才计算 z 分数；
 * σ=0（所有人完全一样）不产生标记，否则会把全体标成异常。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Slf4j
@Service
public class DriverKpiServiceImpl extends ServiceImpl<DriverKpiMonthMapper, DriverKpiMonth>
        implements IDriverKpiService {

    /** 已作废：不计入任何指标 */
    private static final int JOB_CANCELLED = 5;
    /** 已完成 */
    private static final int JOB_COMPLETED = 4;
    /** 理赔责任方：司机 */
    private static final String PARTY_DRIVER = "DRIVER";
    /** 至少这么多样本才做 σ 判定，样本太少的"离群"没有统计意义 */
    private static final int MIN_SIGMA_SAMPLES = 3;

    @Autowired
    private IDriverJobService driverJobService;

    @Autowired
    private ITaskTransportService taskTransportService;

    @Autowired
    private ITransportOrderTaskService transportOrderTaskService;

    @Autowired
    private ExceptionClaimFeign exceptionClaimFeign;

    @Autowired
    private ComplaintFeign complaintFeign;

    @Autowired
    private DriverFeign driverFeign;

    @Autowired
    private UserFeign userFeign;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate txTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    /** ±σ 阈值，外部化：默认 2σ（统计学惯例），改配置即可调松紧 */
    @Value("${kpi.sigma-threshold:2}")
    private double sigmaThreshold;

    @Override
    public Map<String, Object> rebuild(String month, Long operatorId) {
        // 取数（含跨服务 Feign）放在事务外，只把最后的写段收进短事务，避免长事务占连接与远端抖动放大（P1-#12）
        YearMonth ym = parseMonth(month);
        String statMonth = ym.toString();
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.atEndOfMonth().atTime(23, 59, 59);

        List<DriverJob> jobs = driverJobService.list(new LambdaQueryWrapper<DriverJob>()
                .ne(DriverJob::getStatus, JOB_CANCELLED)
                .isNotNull(DriverJob::getDriverId)
                .ge(DriverJob::getCreateTime, from)
                .le(DriverJob::getCreateTime, to));

        Map<Long, List<DriverJob>> byDriver = jobs.stream()
                .collect(Collectors.groupingBy(DriverJob::getDriverId, LinkedHashMap::new, Collectors.toList()));

        // 理赔 → 司机：运单(id) → 任务(id) → 司机作业(任务 id) → 司机
        Map<Long, long[]> exceptionByDriver = new HashMap<>();
        Map<Long, BigDecimal> claimAmountByDriver = new HashMap<>();
        applyClaims(statMonth, byDriver, exceptionByDriver, claimAmountByDriver);

        // 客服工单 → 司机投诉数（C19，complaintCount 真实数据源，替代原硬编码 0）
        Map<Long, Integer> complaintByDriver = applyComplaints(statMonth);

        Map<Long, String> driverNames = loadDriverNames(byDriver.keySet());

        LocalDateTime now = LocalDateTime.now();
        List<DriverKpiMonth> computed = new ArrayList<>(byDriver.size());
        for (Map.Entry<Long, List<DriverJob>> entry : byDriver.entrySet()) {
            Long driverId = entry.getKey();
            List<DriverJob> list = entry.getValue();

            int jobCount = list.size();
            int completed = (int) list.stream().filter(j -> j.getStatus() != null && j.getStatus() == JOB_COMPLETED).count();
            int onTime = 0;
            int late = 0;
            long delaySum = 0L;
            for (DriverJob job : list) {
                if (job.getActualArrivalTime() == null) {
                    continue;
                }
                if (job.getPlanArrivalTime() == null) {
                    // 没有计划到达时间就没有"准时"的参照系，既不算准时也不算晚到
                    continue;
                }
                if (!job.getActualArrivalTime().isAfter(job.getPlanArrivalTime())) {
                    onTime++;
                } else {
                    late++;
                    delaySum += Duration.between(job.getPlanArrivalTime(), job.getActualArrivalTime()).toMinutes();
                }
            }

            DriverKpiMonth row = new DriverKpiMonth();
            row.setStatMonth(statMonth);
            row.setDriverId(driverId);
            row.setDriverName(driverNames.get(driverId));
            row.setJobCount(jobCount);
            row.setCompletedCount(completed);
            row.setOnTimeCount(onTime);
            row.setLateCount(late);
            row.setOnTimeRate(rate(onTime, onTime + late));
            row.setAvgDelayMinutes(late == 0 ? null
                    : BigDecimal.valueOf(delaySum).divide(BigDecimal.valueOf(late), 1, RoundingMode.HALF_UP));
            row.setExceptionCount(exceptionByDriver.containsKey(driverId)
                    ? (int) exceptionByDriver.get(driverId)[0] : 0);
            row.setClaimAmount(claimAmountByDriver.getOrDefault(driverId, BigDecimal.ZERO));
            // 投诉次数（C19）：本月已关闭且定责到该司机的工单数；工单服务不可用时 applyComplaints 已记 0。
            row.setComplaintCount(complaintByDriver.getOrDefault(driverId, 0));
            row.setSigmaFlag(DriverKpiMonth.SIGMA_NORMAL);
            row.setComputeTime(now);
            row.setUpdateBy(operatorId);
            row.setUpdateTime(now);
            computed.add(row);
        }

        // ±2σ：基于本月全部司机的准时率分布
        SigmaStat sigma = computeSigma(computed);
        for (DriverKpiMonth row : computed) {
            if (sigma.applicable && row.getOnTimeRate() != null) {
                BigDecimal z = sigma.z(row.getOnTimeRate());
                row.setSigmaZ(z);
                if (z.abs().doubleValue() > sigmaThreshold) {
                    row.setSigmaFlag(z.signum() > 0 ? DriverKpiMonth.SIGMA_HIGH : DriverKpiMonth.SIGMA_LOW);
                }
            }
        }

        txTemplate().executeWithoutResult(status ->
                persistRebuildRows(computed, statMonth, now, operatorId));

        log.info("[司机绩效] 归集完成: month={}, 司机数={}, σ样本={}", statMonth, computed.size(), sigma.samples);

        List<Map<String, Object>> rows = computed.stream()
                .sorted(Comparator.comparing(DriverKpiMonth::getJobCount, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toRow)
                .collect(Collectors.toList());

        Map<String, Object> sigmaVo = new LinkedHashMap<>();
        sigmaVo.put("mean", sigma.applicable ? sigma.mean : null);
        sigmaVo.put("std", sigma.applicable ? sigma.std : null);
        sigmaVo.put("samples", sigma.samples);
        sigmaVo.put("threshold", BigDecimal.valueOf(sigmaThreshold));

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("month", statMonth);
        vo.put("driverCount", computed.size());
        vo.put("sigma", sigmaVo);
        vo.put("rows", rows);
        vo.put("scopeNote", "按作业创建月份归属；作废作业不计；准时率分母只含有实际到达时间的作业，"
                + "分母为 0 显示未采集；异常只含责任方=司机且已定责的理赔；±" + sigmaThreshold
                + "σ 标记不参与任何扣罚，仅提示。");
        return vo;
    }

    /**
     * 写段：一次查询既有行，批量 insert/update，替代逐条「查-判-写」（P1-#12）。
     * 并发归集撞 uk_tenant_driver_month 时退化为逐条 upsert，不再整批回滚。
     */
    private void persistRebuildRows(List<DriverKpiMonth> computed, String statMonth,
                                    LocalDateTime now, Long operatorId) {
        Map<Long, Long> existingIds = lambdaQuery()
                .eq(DriverKpiMonth::getStatMonth, statMonth)
                .list().stream()
                .collect(Collectors.toMap(DriverKpiMonth::getDriverId, DriverKpiMonth::getId, (a, b) -> b));
        List<DriverKpiMonth> toInsert = new ArrayList<>();
        List<DriverKpiMonth> toUpdate = new ArrayList<>();
        for (DriverKpiMonth row : computed) {
            Long id = existingIds.get(row.getDriverId());
            if (id == null) {
                row.setCreateBy(operatorId);
                row.setCreateTime(now);
                toInsert.add(row);
            } else {
                row.setId(id);
                toUpdate.add(row);
            }
        }
        try {
            if (!toInsert.isEmpty()) {
                saveBatch(toInsert);
            }
            if (!toUpdate.isEmpty()) {
                updateBatchById(toUpdate);
            }
        } catch (DuplicateKeyException e) {
            log.warn("[司机绩效] 批量写入撞唯一键（并发归集），退化为逐条 upsert: month={}", statMonth);
            for (DriverKpiMonth row : computed) {
                upsertOne(row, statMonth, now, operatorId);
            }
        }
    }

    /** 逐条 upsert：存在即更新；insert 撞唯一键再回读更新，保证并发下不丢归集结果 */
    private void upsertOne(DriverKpiMonth row, String statMonth, LocalDateTime now, Long operatorId) {
        DriverKpiMonth existing = lambdaQuery()
                .eq(DriverKpiMonth::getStatMonth, statMonth)
                .eq(DriverKpiMonth::getDriverId, row.getDriverId())
                .one();
        if (existing == null) {
            try {
                row.setCreateBy(operatorId);
                row.setCreateTime(now);
                save(row);
            } catch (DuplicateKeyException e) {
                DriverKpiMonth again = lambdaQuery()
                        .eq(DriverKpiMonth::getStatMonth, statMonth)
                        .eq(DriverKpiMonth::getDriverId, row.getDriverId())
                        .one();
                if (again != null) {
                    row.setId(again.getId());
                    updateById(row);
                }
            }
        } else {
            row.setId(existing.getId());
            updateById(row);
        }
    }

    @Override
    public IPage<DriverKpiMonth> page(Integer page, Integer pageSize, String month, Long driverId) {
        return lambdaQuery()
                .eq(StringUtils.isNotBlank(month), DriverKpiMonth::getStatMonth, month)
                .eq(driverId != null, DriverKpiMonth::getDriverId, driverId)
                .orderByDesc(DriverKpiMonth::getStatMonth)
                .orderByDesc(DriverKpiMonth::getJobCount)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public Map<String, Object> summary(String month) {
        YearMonth ym = parseMonth(month);
        List<DriverKpiMonth> rows = lambdaQuery()
                .eq(DriverKpiMonth::getStatMonth, ym.toString())
                .list();

        int jobCount = 0;
        int arrived = 0;
        int onTime = 0;
        int exceptionCount = 0;
        int flagged = 0;
        BigDecimal claimAmount = BigDecimal.ZERO;
        for (DriverKpiMonth row : rows) {
            jobCount += row.getJobCount() == null ? 0 : row.getJobCount();
            int on = row.getOnTimeCount() == null ? 0 : row.getOnTimeCount();
            int late = row.getLateCount() == null ? 0 : row.getLateCount();
            onTime += on;
            arrived += on + late;
            exceptionCount += row.getExceptionCount() == null ? 0 : row.getExceptionCount();
            claimAmount = claimAmount.add(row.getClaimAmount() == null ? BigDecimal.ZERO : row.getClaimAmount());
            if (row.getSigmaFlag() != null && row.getSigmaFlag() != DriverKpiMonth.SIGMA_NORMAL) {
                flagged++;
            }
        }

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("month", ym.toString());
        vo.put("driverCount", rows.size());
        vo.put("jobCount", jobCount);
        vo.put("onTimeRate", rate(onTime, arrived));
        vo.put("exceptionCount", exceptionCount);
        vo.put("claimAmount", claimAmount);
        vo.put("flaggedCount", flagged);
        vo.put("collected", !rows.isEmpty());
        return vo;
    }

    @Override
    public List<Map<String, Object>> taskTimeliness(List<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<TaskTransport> tasks = taskTransportService.listByIds(taskIds);
        if (tasks.isEmpty()) {
            return new ArrayList<>();
        }
        List<TransportOrderTask> links = transportOrderTaskService.list(
                new LambdaQueryWrapper<TransportOrderTask>().in(TransportOrderTask::getTaskId, taskIds));
        Map<Long, Long> orderByTask = new HashMap<>();
        for (TransportOrderTask link : links) {
            // 同一任务理论上只挂一张运单；多段中转时取第一个，够做绩效归因
            orderByTask.putIfAbsent(link.getTaskId(), link.getTransportOrderId());
        }
        List<Map<String, Object>> rows = new ArrayList<>(tasks.size());
        for (TaskTransport task : tasks) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("taskId", task.getId());
            row.put("transportOrderId", orderByTask.get(task.getId()));
            row.put("planArrivalTime", task.getPlanArrivalTime());
            row.put("actualArrivalTime", task.getActualArrivalTime());
            rows.add(row);
        }
        return rows;
    }

    // ==================== 内部方法 ====================

    /**
     * 把"责任方=司机的理赔"归因到本月作业的司机身上。
     *
     * <p>链路：理赔 tran_order_id（work_transport_order.id）→ work_transport_order_task →
     * task_id（work_task_transport.id）→ 本月作业（work_driver_job.task_transport_id）→ 司机。</p>
     */
    @SuppressWarnings("unchecked")
    private void applyClaims(String statMonth, Map<Long, List<DriverJob>> byDriver,
                             Map<Long, long[]> exceptionByDriver, Map<Long, BigDecimal> claimAmountByDriver) {
        Result result;
        try {
            result = exceptionClaimFeign.monthDetail(statMonth, List.of(PARTY_DRIVER));
        } catch (Exception e) {
            // oms 不可用时不阻断绩效归集：异常数记 0 并在日志留痕，页面仍能看趟次与准时率
            log.warn("[司机绩效] 取理赔明细失败，本月异常数按 0 记: month={}", statMonth, e);
            return;
        }
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof List)) {
            return;
        }
        List<Map<String, Object>> claims = (List<Map<String, Object>>) data;
        if (claims.isEmpty()) {
            return;
        }

        Set<Long> transportOrderIds = new HashSet<>();
        for (Map<String, Object> claim : claims) {
            Long transportOrderId = toLong(claim.get("tranOrderId"));
            if (transportOrderId != null) {
                transportOrderIds.add(transportOrderId);
            }
        }
        if (transportOrderIds.isEmpty()) {
            return;
        }

        List<TransportOrderTask> links = transportOrderTaskService.list(
                new LambdaQueryWrapper<TransportOrderTask>()
                        .in(TransportOrderTask::getTransportOrderId, transportOrderIds));
        Map<Long, List<Long>> taskIdsByOrder = new HashMap<>();
        for (TransportOrderTask link : links) {
            taskIdsByOrder.computeIfAbsent(link.getTransportOrderId(), k -> new ArrayList<>()).add(link.getTaskId());
        }

        // 本月作业内：任务 id → 司机 id（同一任务若被改派过会有多行，取第一个归属司机）
        Map<Long, Long> driverByTask = new HashMap<>();
        for (Map.Entry<Long, List<DriverJob>> entry : byDriver.entrySet()) {
            for (DriverJob job : entry.getValue()) {
                if (job.getTaskTransportId() != null) {
                    driverByTask.putIfAbsent(job.getTaskTransportId(), entry.getKey());
                }
            }
        }

        for (Map<String, Object> claim : claims) {
            Long transportOrderId = toLong(claim.get("tranOrderId"));
            List<Long> taskIds = taskIdsByOrder.get(transportOrderId);
            if (taskIds == null) {
                continue;
            }
            BigDecimal amount = toDecimal(claim.get("compensateAmount"));
            for (Long taskId : taskIds) {
                Long driverId = driverByTask.get(taskId);
                if (driverId == null) {
                    continue;
                }
                exceptionByDriver.computeIfAbsent(driverId, k -> new long[1])[0]++;
                claimAmountByDriver.merge(driverId, amount == null ? BigDecimal.ZERO : amount, BigDecimal::add);
                // 一张理赔只归第一个能匹配到的司机，避免多段运输重复计数
                break;
            }
        }
    }

    /**
     * 客服工单投诉数归集（C19，《C19落地方案》D3）：取 oms 本月「已关闭且定责到司机」的工单，按 driver_id 计数。
     *
     * <p>与理赔归因（applyClaims）是两个独立指标，不合并。oms 不可用时记 0，不阻断绩效归集（同 applyClaims 降级口径）。</p>
     */
    @SuppressWarnings("unchecked")
    private Map<Long, Integer> applyComplaints(String statMonth) {
        Map<Long, Integer> byDriver = new HashMap<>();
        Result result;
        try {
            result = complaintFeign.countByDriver(statMonth);
        } catch (Exception e) {
            log.warn("[司机绩效] 取工单投诉数失败，本月投诉数按 0 记: month={}", statMonth, e);
            return byDriver;
        }
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof List)) {
            return byDriver;
        }
        for (Object o : (List<Object>) data) {
            if (o instanceof Map) {
                Map<String, Object> row = (Map<String, Object>) o;
                Long driverId = toLong(row.get("driverId"));
                Object cnt = row.get("cnt");
                if (driverId != null && cnt instanceof Number) {
                    byDriver.put(driverId, ((Number) cnt).intValue());
                }
            }
        }
        return byDriver;
    }

    /** 司机姓名：driver_id → user_id → sys_user.name（司机档案本身不存姓名） */
    private Map<Long, String> loadDriverNames(Set<Long> driverIds) {
        Map<Long, String> names = new HashMap<>();
        if (driverIds.isEmpty()) {
            return names;
        }
        try {
            List<String> ids = driverIds.stream().map(String::valueOf).collect(Collectors.toList());
            List<TruckDriverDto> drivers = driverFeign.findAll(ids);
            if (drivers == null || drivers.isEmpty()) {
                return names;
            }
            Map<Long, Long> userIdByDriver = new HashMap<>();
            List<Long> userIds = new ArrayList<>();
            for (TruckDriverDto driver : drivers) {
                Long driverId = toLong(driver.getId());
                Long userId = toLong(driver.getUserId());
                if (driverId != null && userId != null) {
                    userIdByDriver.put(driverId, userId);
                    userIds.add(userId);
                }
            }
            if (userIds.isEmpty()) {
                return names;
            }
            List<UserDTO> users = userFeign.list(userIds, null, null, null);
            Map<Long, String> nameByUser = new HashMap<>();
            if (users != null) {
                for (UserDTO user : users) {
                    if (user.getId() != null) {
                        nameByUser.put(user.getId(), user.getName());
                    }
                }
            }
            for (Map.Entry<Long, Long> entry : userIdByDriver.entrySet()) {
                String name = nameByUser.get(entry.getValue());
                if (StringUtils.isNotBlank(name)) {
                    names.put(entry.getKey(), name);
                }
            }
        } catch (Exception e) {
            // 姓名取不到不影响指标：列表里显示司机 id，不阻断归集
            log.warn("[司机绩效] 取司机姓名失败，driver_name 留空", e);
        }
        return names;
    }

    private SigmaStat computeSigma(List<DriverKpiMonth> rows) {
        List<BigDecimal> samples = rows.stream()
                .map(DriverKpiMonth::getOnTimeRate)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
        SigmaStat stat = new SigmaStat();
        stat.samples = samples.size();
        if (samples.size() < MIN_SIGMA_SAMPLES) {
            return stat;
        }
        BigDecimal sum = samples.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal mean = sum.divide(BigDecimal.valueOf(samples.size()), 4, RoundingMode.HALF_UP);
        BigDecimal varianceSum = samples.stream()
                .map(v -> v.subtract(mean).pow(2))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        double std = Math.sqrt(varianceSum.divide(BigDecimal.valueOf(samples.size()), 8, RoundingMode.HALF_UP).doubleValue());
        if (std <= 0.0000001) {
            return stat;
        }
        stat.mean = mean;
        stat.std = BigDecimal.valueOf(std).setScale(4, RoundingMode.HALF_UP);
        stat.stdValue = std;
        stat.applicable = true;
        return stat;
    }

    private Map<String, Object> toRow(DriverKpiMonth row) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", row.getId());
        vo.put("statMonth", row.getStatMonth());
        vo.put("driverId", row.getDriverId());
        vo.put("driverName", row.getDriverName());
        vo.put("jobCount", row.getJobCount());
        vo.put("completedCount", row.getCompletedCount());
        vo.put("onTimeCount", row.getOnTimeCount());
        vo.put("lateCount", row.getLateCount());
        vo.put("onTimeRate", row.getOnTimeRate());
        vo.put("avgDelayMinutes", row.getAvgDelayMinutes());
        vo.put("exceptionCount", row.getExceptionCount());
        vo.put("claimAmount", row.getClaimAmount());
        vo.put("sigmaFlag", row.getSigmaFlag());
        vo.put("sigmaZ", row.getSigmaZ());
        return vo;
    }

    private YearMonth parseMonth(String month) {
        if (StringUtils.isBlank(month)) {
            return YearMonth.now();
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("月份格式应为 yyyy-MM");
        }
    }

    /** 比率（百分数，两位小数）；分母 0 返回 null，页面显示"未采集" */
    private BigDecimal rate(int numerator, int denominator) {
        if (denominator == 0) {
            return null;
        }
        // 整数运算后除法，避免 double 中间结果精度隐患（P2-#20）
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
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
            return null;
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
            return null;
        }
    }

    /** σ 统计结果：样本不足或 σ=0 时 applicable=false，不产生任何标记 */
    private static final class SigmaStat {
        private boolean applicable;
        private int samples;
        private BigDecimal mean;
        private BigDecimal std;
        private double stdValue;

        private BigDecimal z(BigDecimal value) {
            BigDecimal diff = value.subtract(mean);
            return BigDecimal.valueOf(diff.doubleValue() / stdValue).setScale(2, RoundingMode.HALF_UP);
        }
    }
}
