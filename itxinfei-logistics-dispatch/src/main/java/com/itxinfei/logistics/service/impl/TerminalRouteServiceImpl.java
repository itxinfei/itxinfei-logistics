package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import com.itxinfei.logistics.common.geo.GeoMath;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.OptimizerTerminalRouteRequest;
import com.itxinfei.logistics.DTO.OptimizerTerminalRouteResponse;
import com.itxinfei.logistics.DTO.TerminalRoutePlanPointDTO;
import com.itxinfei.logistics.DTO.TerminalRouteResult;
import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;
import com.itxinfei.logistics.enums.TerminalRouteStatus;
import com.itxinfei.logistics.feign.OptimizerTerminalRouteFeign;
import com.itxinfei.logistics.feign.WorkCourierRouteFeign;
import com.itxinfei.logistics.feign.WorkTerminalRouteSnapshotFeign;
import com.itxinfei.logistics.metrics.TerminalRouteMetrics;
import com.itxinfei.logistics.service.ITerminalRouteService;
import com.itxinfei.logistics.service.TerminalRouteSolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 末端路径（TSP）重算实现（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>主路径 optimizer OR-Tools，兜底本地 {@link TerminalRouteSolver}；两者都拿距离矩阵，
 * 矩阵由本类的 {@link #buildMatrix} 构造：优先百度 {@code drivingDistance}（实际道路），
 * 外呼预算耗尽或返回空时用 {@link GeoMath#haversineMeters} 直线概算。因此
 * 「没配 AK / 百度超时」只会让路线质量退化，不会让重算失败。</p>
 *
 * <p>回写范围：只写「有坐标、参与求解」的任务。没有坐标的任务保持原 route_seq 不动
 * （通常为 NULL，排序时自然排最后），避免把它们的 planned_arrive_time 清成空值。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Service
public class TerminalRouteServiceImpl implements ITerminalRouteService {

    /** 参与求解的最少点数：1 个点无「排序」意义，直接判定不可解 */
    private static final int MIN_SOLVABLE_POINTS = 2;

    /** 与 optimizer 端 SolveTerminalRouteRequest 的上限保持一致 */
    private static final int MAX_SOLVE_POINTS = 50;

    /**
     * 单次求解的百度外呼预算。N 个点理论要 N*(N-1) 次，50 点就是 2450 次——
     * 即便有 30 分钟缓存，首次冷算也会把请求线程钉死，故设预算，超出部分用直线距离补齐。
     */
    private static final int ROAD_DISTANCE_MAX_CALLS = 120;

    /** optimizer 单次求解时间上限（毫秒），与 OrToolsTerminalRouteEngine 默认同值 */
    private static final int OPTIMIZER_TIME_LIMIT_MS = 2_000;

    /** 预计到达时间的兜底时速（米/秒，≈25km/h，城区末端含等灯） */
    private static final double AVG_SPEED_METERS_PER_SECOND = 6.9;

    private static final String ENGINE_OR_TOOLS = "OR_TOOLS";
    private static final String ENGINE_LOCAL_GREEDY = "LOCAL_GREEDY";
    /** 人工调序：没有求解引擎，顺序由调度给定 */
    private static final String ENGINE_MANUAL = "MANUAL";
    private static final int ALGORITHM_OR_TOOLS = 4;
    /** 人工调序算法码（与 terminal_route_snapshot.algorithm 口径一致：5=人工调序） */
    private static final int ALGORITHM_MANUAL = 5;

    /** 快照 adjusted：人工微调过 */
    private static final int ADJUSTED_YES = 1;

    @Autowired
    private WorkCourierRouteFeign workCourierRouteFeign;

    @Autowired
    private WorkTerminalRouteSnapshotFeign workTerminalRouteSnapshotFeign;

    @Autowired
    private OptimizerTerminalRouteFeign optimizerTerminalRouteFeign;

    @Autowired
    private TerminalRouteSolver terminalRouteSolver;

    @Autowired
    private BaiduGeoClient baiduGeoClient;

    @Autowired
    private TerminalRouteMetrics terminalRouteMetrics;

    @Override
    public TerminalRouteResult recalculate(Long courierId, String reason) {
        terminalRouteMetrics.recordTriggered(reason);
        long startedAt = System.currentTimeMillis();
        if (courierId == null) {
            terminalRouteMetrics.recordSkipped(TerminalRouteStatus.FAILED.name());
            return TerminalRouteResult.of(TerminalRouteStatus.FAILED, null, "快递员id为空");
        }

        try {
            List<CourierRoutePointDTO> points = workCourierRouteFeign.listCourierRoutePoints(courierId);
            if (points == null || points.isEmpty()) {
                terminalRouteMetrics.recordSkipped(TerminalRouteStatus.NOT_ENOUGH_POINTS.name());
                return TerminalRouteResult.of(TerminalRouteStatus.NOT_ENOUGH_POINTS, courierId,
                        "没有剩余末端停靠点");
            }

            List<CourierRoutePointDTO> solvable = new ArrayList<>();
            List<double[]> coords = new ArrayList<>();
            for (CourierRoutePointDTO point : points) {
                double[] coord = parseCoord(point.getLng(), point.getLat());
                if (coord != null) {
                    solvable.add(point);
                    coords.add(coord);
                }
            }
            if (solvable.size() < MIN_SOLVABLE_POINTS) {
                terminalRouteMetrics.recordSkipped(TerminalRouteStatus.NOT_ENOUGH_POINTS.name());
                return TerminalRouteResult.of(TerminalRouteStatus.NOT_ENOUGH_POINTS, courierId,
                        "带坐标的剩余停靠点不足 " + MIN_SOLVABLE_POINTS + " 个，不重排");
            }
            if (solvable.size() > MAX_SOLVE_POINTS) {
                // 截断而不是报错：超长时只排前 MAX_SOLVE_POINTS 个（序号已按现计划顺序），其余保持不动
                solvable = new ArrayList<>(solvable.subList(0, MAX_SOLVE_POINTS));
                coords = new ArrayList<>(coords.subList(0, MAX_SOLVE_POINTS));
                log.warn("[末端路线] 点数超上限，仅重排前 {} 个: courierId={}", MAX_SOLVE_POINTS, courierId);
            }

            int n = solvable.size();
            long[][] matrix = buildMatrix(coords);

            List<Integer> order;
            String engine;
            Integer algorithm;
            Long totalMeters;
            OptimizerTerminalRouteResponse response = solveByOptimizer(courierId, solvable, matrix, n);
            if (response != null && response.solved() && validOrder(response.visitOrder(), n)) {
                order = new ArrayList<>(response.visitOrder());
                engine = ENGINE_OR_TOOLS;
                algorithm = ALGORITHM_OR_TOOLS;
                totalMeters = response.totalMeters() == null ? pathLength(order, matrix) : response.totalMeters();
                log.info("[末端路线] optimizer 求解成功: courierId={}, engine={}, meters={}, order={}",
                        courierId, response.engine(), totalMeters, order);
            } else {
                TerminalRouteSolver.Solution local = terminalRouteSolver.solve(n, matrix, 0);
                order = local.visitOrder();
                engine = ENGINE_LOCAL_GREEDY;
                algorithm = TerminalRouteSolver.ALGORITHM_GREEDY_2OPT;
                totalMeters = local.totalMeters();
                log.warn("[末端路线] 降级本地贪心: courierId={}, reason={}, meters={}",
                        courierId, response == null ? "optimizer 调用失败" : response.message(), totalMeters);
            }

            long solvedMillis = System.currentTimeMillis() - startedAt;
            terminalRouteMetrics.recordSolveMillis(solvedMillis);
            terminalRouteMetrics.recordTotalMeters(totalMeters);

            List<TerminalRoutePlanPointDTO> plan = buildPlan(solvable, order, matrix);
            int updated = workCourierRouteFeign.saveCourierRoutePlan(courierId, plan);
            terminalRouteMetrics.recordSolved(engine);
            // 快照写入失败只告警：离线包数据源缺一份不构成排线失败（《109》§4.3）
            saveSnapshotQuietly(courierId, applyOrder(solvable, order), totalMeters, algorithm, null);

            TerminalRouteResult result = TerminalRouteResult.of(TerminalRouteStatus.SOLVED, courierId,
                    "重排完成：引擎=" + engine + "，点数=" + n + "，总里程=" + totalMeters + "m，回写=" + updated);
            result.setSolvedPoints(n);
            result.setUpdatedTasks(updated);
            result.setEngine(engine);
            result.setAlgorithm(algorithm);
            result.setTotalMeters(totalMeters);
            result.setSolveDurationMs(solvedMillis);
            log.info("[末端路线] 重算完成: {}", result.getMessage());
            return result;
        } catch (Exception e) {
            log.error("[末端路线] 重算异常: courierId={}, reason={}", courierId, reason, e);
            terminalRouteMetrics.recordSkipped(TerminalRouteStatus.FAILED.name());
            return TerminalRouteResult.of(TerminalRouteStatus.FAILED, courierId,
                    "末端路线重算失败: " + e.getClass().getSimpleName() + ": " + safeMessage(e));
        }
    }

    @Override
    public List<CourierRoutePointDTO> todayRoute(Long courierId) {
        if (courierId == null) {
            return List.of();
        }
        List<CourierRoutePointDTO> points = workCourierRouteFeign.listCourierRoutePoints(courierId);
        return points == null ? List.of() : points;
    }

    @Override
    public TerminalRouteResult adjust(Long courierId, List<Long> taskIds) {
        terminalRouteMetrics.recordTriggered(REASON_ADJUST);
        long startedAt = System.currentTimeMillis();
        if (courierId == null) {
            terminalRouteMetrics.recordSkipped(TerminalRouteStatus.FAILED.name());
            return TerminalRouteResult.of(TerminalRouteStatus.FAILED, null, "快递员id为空");
        }
        if (taskIds == null || taskIds.isEmpty()) {
            terminalRouteMetrics.recordSkipped(TerminalRouteStatus.FAILED.name());
            return TerminalRouteResult.of(TerminalRouteStatus.FAILED, courierId, "人工调序的任务顺序为空");
        }

        try {
            List<CourierRoutePointDTO> points = workCourierRouteFeign.listCourierRoutePoints(courierId);
            if (points == null || points.isEmpty()) {
                terminalRouteMetrics.recordSkipped(TerminalRouteStatus.NOT_ENOUGH_POINTS.name());
                return TerminalRouteResult.of(TerminalRouteStatus.NOT_ENOUGH_POINTS, courierId,
                        "没有剩余末端停靠点，无需调序");
            }

            Map<Long, CourierRoutePointDTO> byTaskId = new HashMap<>();
            for (CourierRoutePointDTO point : points) {
                if (point.getTaskId() != null) {
                    byTaskId.put(point.getTaskId(), point);
                }
            }

            Set<Long> arranged = new LinkedHashSet<>();
            List<CourierRoutePointDTO> ordered = new ArrayList<>(points.size());
            List<Long> unknown = new ArrayList<>();
            for (Long taskId : taskIds) {
                if (taskId == null || !arranged.add(taskId)) {
                    // 重复只认第一次，空值跳过：拖拽组件偶尔会重复上报
                    continue;
                }
                CourierRoutePointDTO point = byTaskId.get(taskId);
                if (point == null) {
                    unknown.add(taskId);
                    continue;
                }
                ordered.add(point);
            }
            if (!unknown.isEmpty()) {
                // 整单拒绝而不是跳过坏 id：跳过会让用户以为调好了，实际顺序和眼前的不一致
                terminalRouteMetrics.recordSkipped(TerminalRouteStatus.FAILED.name());
                return TerminalRouteResult.of(TerminalRouteStatus.FAILED, courierId,
                        "以下任务不属于该快递员的剩余停靠点，已拒绝调序: " + unknown);
            }
            // 未列出的剩余任务按原顺序补在末尾（前端分页漏传时不至于把任务挤出路线）
            for (CourierRoutePointDTO point : points) {
                if (point.getTaskId() == null || !arranged.contains(point.getTaskId())) {
                    ordered.add(point);
                }
            }

            LocalDateTime base = LocalDateTime.now();
            double cumulativeMeters = 0d;
            List<TerminalRoutePlanPointDTO> plan = new ArrayList<>(ordered.size());
            for (int position = 0; position < ordered.size(); position++) {
                if (position > 0) {
                    cumulativeMeters += segmentMeters(ordered.get(position - 1), ordered.get(position));
                }
                TerminalRoutePlanPointDTO item = new TerminalRoutePlanPointDTO();
                item.setTaskId(ordered.get(position).getTaskId());
                item.setSeq(position + 1);
                item.setPlannedArriveTime(base.plusSeconds(
                        Math.round(cumulativeMeters / AVG_SPEED_METERS_PER_SECOND)));
                plan.add(item);
            }
            long totalMeters = Math.round(cumulativeMeters);

            int updated = workCourierRouteFeign.saveCourierRoutePlan(courierId, plan);
            long solvedMillis = System.currentTimeMillis() - startedAt;
            terminalRouteMetrics.recordSolved(ENGINE_MANUAL);
            terminalRouteMetrics.recordSolveMillis(solvedMillis);
            terminalRouteMetrics.recordTotalMeters(totalMeters);
            saveSnapshotQuietly(courierId, ordered, totalMeters, ALGORITHM_MANUAL, ADJUSTED_YES);

            TerminalRouteResult result = TerminalRouteResult.of(TerminalRouteStatus.SOLVED, courierId,
                    "人工调序完成：点数=" + ordered.size() + "，总里程=" + totalMeters + "m，回写=" + updated);
            result.setSolvedPoints(ordered.size());
            result.setUpdatedTasks(updated);
            result.setEngine(ENGINE_MANUAL);
            result.setAlgorithm(ALGORITHM_MANUAL);
            result.setTotalMeters(totalMeters);
            result.setSolveDurationMs(solvedMillis);
            log.info("[末端路线] 人工调序完成: {}", result.getMessage());
            return result;
        } catch (Exception e) {
            log.error("[末端路线] 人工调序异常: courierId={}", courierId, e);
            terminalRouteMetrics.recordSkipped(TerminalRouteStatus.FAILED.name());
            return TerminalRouteResult.of(TerminalRouteStatus.FAILED, courierId,
                    "人工调序失败: " + e.getClass().getSimpleName() + ": " + safeMessage(e));
        }
    }

    /**
     * 相邻两点直线距离（米）；任一端未维护坐标按 0 计——人工调序不为此调百度，
     * 只用于推算 planned_arrive_time 与展示总里程，不影响顺序本身。
     */
    private double segmentMeters(CourierRoutePointDTO from, CourierRoutePointDTO to) {
        double[] start = parseCoord(from.getLng(), from.getLat());
        double[] end = parseCoord(to.getLng(), to.getLat());
        if (start == null || end == null) {
            return 0d;
        }
        return GeoMath.haversineMeters(start[0], start[1], end[0], end[1]);
    }

    /** 把「下标顺序」还原成按顺序排列的停靠点，供快照写入复用。 */
    private List<CourierRoutePointDTO> applyOrder(List<CourierRoutePointDTO> points, List<Integer> order) {
        List<CourierRoutePointDTO> ordered = new ArrayList<>(order.size());
        for (Integer index : order) {
            ordered.add(points.get(index));
        }
        return ordered;
    }

    /**
     * 调 optimizer 求解；任何异常都吞掉返回 null（由调用方走本地贪心），
     * 绝不让求解失败中断末端排线（《109》§SPEC-0）。
     */
    private OptimizerTerminalRouteResponse solveByOptimizer(Long courierId,
                                                            List<CourierRoutePointDTO> points,
                                                            long[][] matrix, int n) {
        try {
            List<String> pointIds = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                pointIds.add(String.valueOf(points.get(i).getTaskId()));
            }
            Long tenantId = TenantContextHolder.getTenantId();
            OptimizerTerminalRouteRequest request = new OptimizerTerminalRouteRequest(
                    tenantId == null ? "0" : String.valueOf(tenantId),
                    pointIds, matrix, 0, OPTIMIZER_TIME_LIMIT_MS, Boolean.FALSE);
            return optimizerTerminalRouteFeign.solveTerminalRoute(request);
        } catch (Exception e) {
            log.warn("[末端路线] optimizer 调用失败（将降级本地贪心）: courierId={}, err={}",
                    courierId, e.toString());
            return null;
        }
    }

    /**
     * 校验 optimizer 返回的访问序列可用（长度一致、下标不重复、无越界）——
     * 缺项/多页会导致回写错位，宁可不采用。
     */
    private boolean validOrder(List<Integer> order, int n) {
        if (order == null || order.size() != n) {
            return false;
        }
        boolean[] seen = new boolean[n];
        for (Integer index : order) {
            if (index == null || index < 0 || index >= n || seen[index]) {
                return false;
            }
            seen[index] = true;
        }
        return true;
    }

    /**
     * 组距离矩阵：优先百度实际道路距离，外呼预算耗尽或返回空时用直线概算。
     */
    long[][] buildMatrix(List<double[]> coords) {
        int n = coords.size();
        long[][] matrix = new long[n][n];
        int roadBudget = ROAD_DISTANCE_MAX_CALLS;
        for (int i = 0; i < n; i++) {
            double[] from = coords.get(i);
            for (int j = 0; j < n; j++) {
                if (i == j) {
                    matrix[i][j] = 0L;
                    continue;
                }
                double[] to = coords.get(j);
                long meters = 0L;
                if (roadBudget > 0) {
                    Double road = baiduGeoClient.drivingDistance(
                            lngLat(from[0], from[1]), lngLat(to[0], to[1]));
                    if (road != null && road > 0) {
                        meters = Math.round(road);
                        roadBudget--;
                    }
                }
                if (meters == 0L) {
                    meters = Math.max(1L, Math.round(
                            GeoMath.haversineMeters(from[0], from[1], to[0], to[1])));
                }
                matrix[i][j] = meters;
            }
        }
        return matrix;
    }

    /**
     * 按新顺序生成回写明细：seq 从 1 连续编号，planned_arrive_time 用累计行驶时长推算。
     */
    List<TerminalRoutePlanPointDTO> buildPlan(List<CourierRoutePointDTO> solvable,
                                              List<Integer> order, long[][] matrix) {
        LocalDateTime base = LocalDateTime.now();
        long cumulativeMeters = 0L;
        List<TerminalRoutePlanPointDTO> plan = new ArrayList<>(order.size());
        for (int position = 0; position < order.size(); position++) {
            int index = order.get(position);
            if (position > 0) {
                cumulativeMeters += matrix[order.get(position - 1)][index];
            }
            TerminalRoutePlanPointDTO item = new TerminalRoutePlanPointDTO();
            item.setTaskId(solvable.get(index).getTaskId());
            item.setSeq(position + 1);
            item.setPlannedArriveTime(base.plusSeconds(
                    Math.round(cumulativeMeters / AVG_SPEED_METERS_PER_SECOND)));
            plan.add(item);
        }
        return plan;
    }

    /**
     * 写当日路线快照（《109》§4.3，网点离线包数据源）。
     *
     * <p>入参是「已按新顺序排好的停靠点」，seq 直接取位置 +1；失败仅告警返回 0，
     * 绝不中断排线（快照缺一份不该让快递员看不到今日路线）。</p>
     *
     * @param adjusted 0/null=系统自动生成，1=人工调序（写入 terminal_route_snapshot.adjusted）
     * @return 1=新增 2=覆盖 0=未写
     */
    int saveSnapshotQuietly(Long courierId, List<CourierRoutePointDTO> orderedPoints,
                            Long totalMeters, Integer algorithm, Integer adjusted) {
        try {
            TerminalRouteSnapshotDTO dto = new TerminalRouteSnapshotDTO();
            dto.setDate(LocalDate.now());
            dto.setCourierId(courierId);
            dto.setStationId(dominantStationId(orderedPoints));
            dto.setTotalMeters(totalMeters == null ? null : totalMeters.intValue());
            dto.setAlgorithm(algorithm);
            dto.setAdjusted(adjusted);

            List<TerminalRouteSnapshotDTO.Point> points = new ArrayList<>(orderedPoints.size());
            for (int position = 0; position < orderedPoints.size(); position++) {
                CourierRoutePointDTO source = orderedPoints.get(position);
                TerminalRouteSnapshotDTO.Point point = new TerminalRouteSnapshotDTO.Point();
                point.setSeq(position + 1);
                point.setOrderId(source.getOrderId());
                double[] coord = parseCoord(source.getLng(), source.getLat());
                if (coord != null) {
                    point.setLng(coord[0]);
                    point.setLat(coord[1]);
                }
                points.add(point);
            }
            dto.setPoints(points);

            Integer rows = workTerminalRouteSnapshotFeign.upsert(dto);
            log.info("[末端路线] 快照写入: courierId={}, date={}, stationId={}, 点数={}, adjusted={}, 结果={}",
                    courierId, dto.getDate(), dto.getStationId(), points.size(), dto.getAdjusted(), rows);
            return rows == null ? 0 : rows;
        } catch (Exception e) {
            log.warn("[末端路线] 快照写入失败（不影响排线）: courierId={}, err={}", courierId, e.toString());
            return 0;
        }
    }

    /**
     * 起点镇网点：同快递员跨网点时取点数最多的那个（末端派送以主网点为起点）；
     * 全部无网点返回 null（表唯一键含 station_id，NULL 不去重，由写入端先查后写兜住）。
     */
    Long dominantStationId(List<CourierRoutePointDTO> points) {
        Map<Long, Integer> counter = new HashMap<>();
        for (CourierRoutePointDTO point : points) {
            if (point != null && point.getOrgId() != null) {
                counter.merge(point.getOrgId(), 1, Integer::sum);
            }
        }
        return counter.entrySet().stream()
                .max(Map.Entry.<Long, Integer>comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private long pathLength(List<Integer> order, long[][] matrix) {
        long total = 0L;
        for (int i = 0; i + 1 < order.size(); i++) {
            total += matrix[order.get(i)][order.get(i + 1)];
        }
        return total;
    }

    private double[] parseCoord(String lng, String lat) {
        if (lng == null || lat == null || lng.isBlank() || lat.isBlank()) {
            return null;
        }
        try {
            double lngValue = Double.parseDouble(lng.trim());
            double latValue = Double.parseDouble(lat.trim());
            if (lngValue < -180 || lngValue > 180 || latValue < -90 || latValue > 90) {
                return null;
            }
            return new double[]{lngValue, latValue};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String lngLat(double lng, double lat) {
        return lng + "," + lat;
    }

    private String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null ? e.getClass().getSimpleName()
                : (message.length() > 200 ? message.substring(0, 200) : message);
    }
}
