package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.geo.GeoMath;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.StayLoadContextQuery;
import com.itxinfei.logistics.DTO.StayLoadWindowResult;
import com.itxinfei.logistics.DTO.StayLoadWindowResult.Candidate;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.service.IStayLoadContextService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 停留点装卸货上下文服务实现（《93》§SPEC-3.6 / M7 第二批）。
 *
 * <p><b>相位怎么来</b>：装货锚点取 {@code actual_pick_up_time ?? plan_pick_up_time}，
 * 卸货锚点取 {@code actual_delivery_time ?? plan_delivery_time}；落在窗口内即产出一条候选。
 * 这里<b>只给候选、不卡距离</b>——「够不够近」由 common 的 {@code StayContextSelector} 挑选后
 * 交给分类器的 500m 半径判定，两处口径不重复。</p>
 *
 * <p><b>订单号（M7 收尾）</b>：候选额外带 {@code orderNo}（任务→运单→{@code oms_order.order_no}），
 * 供写入侧回填 {@code related_order_id}，让停留点可按订单检索（112 轨迹聚合的直接输入）。</p>
 *
 * <p><b>为什么按租户显式过滤</b>：调用方是系统态（netty 消费者线程 / base 定时任务），
 * 既没有登录态也没有网关注入的租户头，SQL 必须自带租户条件，否则回落 0 恒查空。</p>
 *
 * <p><b>降级策略</b>：auth 抖动时 {@code OrgFeign.list} 返回空列表（见 {@code OrgFeignFallback}），
 * 此时 {@code nearStation} 一律为 false——POSSIBLE_LOAD 判据不成立，停留会落到下一级规则，
 * 不会把「查不到网点」误判成「在网点」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class StayLoadContextServiceImpl implements IStayLoadContextService {

    /** 单次请求窗口数上限：在线单窗调用不受影响；夜间回填一车一天窗口数远小于此 */
    public static final int MAX_WINDOWS = 200;

    /** 站点覆盖半径（米）：与 {@code StayTypeClassifier.ORDER_ADDRESS_RADIUS_METERS} 同值同源 */
    public static final double STATION_RADIUS_METERS = 500.0;

    /** 网点（《07》§16.1 OrgType.BUSINESS_HALL） */
    private static final int ORG_TYPE_BUSINESS_HALL = 4;

    /** 自提点/村级驿站（《07》§16.1 OrgType.PICKUP_POINT） */
    private static final int ORG_TYPE_PICKUP_POINT = 5;

    /** 装货相位（与 common StayLoadCandidate.PHASE_PICKUP 一致） */
    public static final String PHASE_PICKUP = "PICKUP";

    /** 卸货相位（与 common StayLoadCandidate.PHASE_DELIVERY 一致） */
    public static final String PHASE_DELIVERY = "DELIVERY";

    private final TaskTransportMapper taskTransportMapper;
    private final OrgFeign orgFeign;

    public StayLoadContextServiceImpl(TaskTransportMapper taskTransportMapper, OrgFeign orgFeign) {
        this.taskTransportMapper = taskTransportMapper;
        this.orgFeign = orgFeign;
    }

    @Override
    public List<StayLoadWindowResult> loadContext(StayLoadContextQuery query) {
        List<ParsedWindow> parsed = query.windows().stream()
                .map(window -> {
                    LocalDateTime start = IStayLoadContextService.parseWindowTime(window.start());
                    LocalDateTime end = IStayLoadContextService.parseWindowTime(window.end());
                    if (start == null || end == null) {
                        throw new IllegalArgumentException("窗口时间非法");
                    }
                    return new ParsedWindow(window.start(), window.end(), start, end,
                            window.centerLng(), window.centerLat());
                })
                .toList();
        LocalDateTime from = parsed.get(0).start;
        LocalDateTime to = parsed.get(0).end;
        for (ParsedWindow window : parsed) {
            if (window.start.isBefore(from)) {
                from = window.start;
            }
            if (window.end.isAfter(to)) {
                to = window.end;
            }
        }
        List<TaskTransport> tasks = taskTransportMapper.selectStayAnchors(
                query.tenantId(), query.truckId(), from, to);
        Map<Long, String> orderNos = resolveOrderNos(query.tenantId(), tasks);
        List<double[]> stations = loadStations();

        List<StayLoadWindowResult> results = new ArrayList<>(parsed.size());
        for (ParsedWindow window : parsed) {
            results.add(new StayLoadWindowResult(window.rawStart, window.rawEnd,
                    nearStation(stations, window.centerLng, window.centerLat),
                    deriveCandidates(tasks, orderNos, window.start, window.end)));
        }
        return results;
    }

    /**
     * 批量解析任务→订单号（一次查询供本次全部窗口复用，不逐窗口打库）。
     *
     * <p>解析不到的任务在 map 里缺席，候选的 {@code orderNo} 自然是 null——
     * 「拿不到」与「没有」都不阻断停留识别。</p>
     */
    private Map<Long, String> resolveOrderNos(Long tenantId, List<TaskTransport> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> taskIds = tasks.stream().map(TaskTransport::getId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (taskIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> links = new java.util.HashMap<>();
        try {
            List<Object[]> rows = taskTransportMapper.selectOrderNosByTaskIds(tenantId, taskIds);
            if (rows != null) {
                for (Object[] row : rows) {
                    if (row == null || row.length < 2 || row[0] == null || row[1] == null) {
                        continue;
                    }
                    // 一个任务挂多张运单时取首行：按订单检索是"命中任一即算"
                    links.putIfAbsent(((Number) row[0]).longValue(), String.valueOf(row[1]));
                }
            }
        } catch (Exception e) {
            // 订单归属是增强项：查失败只当"未解析"，不影响相位判定与停留落库
            log.warn("[停留上下文] 任务→订单解析失败，本次候选不带订单号: tenantId={}, err={}",
                    tenantId, e.getMessage());
        }
        return links;
    }

    /** 解析后的窗口（rawStart/rawEnd 原样回显） */
    private record ParsedWindow(String rawStart, String rawEnd, LocalDateTime start, LocalDateTime end,
                                Double centerLng, Double centerLat) {
    }

    /**
     * 由锚点推导装/卸候选；锚点缺失（未排计划）的任务不产候选。
     *
     * <p>规格字面写「PICKUP/DELIVERED 状态订单」，实际 work 状态机无这两个值，
     * 故改用时间锚点推导相位（已在《93》§SPEC-3.6 记注偏差）。</p>
     */
    private List<Candidate> deriveCandidates(List<TaskTransport> tasks, Map<Long, String> orderNos,
                                             LocalDateTime start, LocalDateTime end) {
        List<Candidate> candidates = new ArrayList<>();
        for (TaskTransport task : tasks) {
            String orderNo = task.getId() == null ? null : orderNos.get(task.getId());
            LocalDateTime pickupAnchor = task.getActualPickUpTime() != null
                    ? task.getActualPickUpTime() : task.getPlanPickUpTime();
            if (within(pickupAnchor, start, end)) {
                candidates.add(new Candidate(PHASE_PICKUP, task.getId(),
                        doubleValue(task.getPickupLongitude()), doubleValue(task.getPickupLatitude()),
                        orderNo));
            }
            LocalDateTime deliveryAnchor = task.getActualDeliveryTime() != null
                    ? task.getActualDeliveryTime() : task.getPlanDeliveryTime();
            if (within(deliveryAnchor, start, end)) {
                candidates.add(new Candidate(PHASE_DELIVERY, task.getId(),
                        doubleValue(task.getDeliverLongitude()), doubleValue(task.getDeliverLatitude()),
                        orderNo));
            }
        }
        return candidates;
    }

    private List<double[]> loadStations() {
        List<double[]> stations = new ArrayList<>();
        appendOrgCoordinates(stations, ORG_TYPE_BUSINESS_HALL);
        appendOrgCoordinates(stations, ORG_TYPE_PICKUP_POINT);
        return stations;
    }

    private void appendOrgCoordinates(List<double[]> target, Integer orgType) {
        try {
            List<OrgDTO> orgs = orgFeign.list(orgType, null, null, null, null);
            if (orgs == null) {
                return;
            }
            for (OrgDTO org : orgs) {
                Double lng = parseCoordinate(org.getLongitude());
                Double lat = parseCoordinate(org.getLatitude());
                if (lng != null && lat != null) {
                    target.add(new double[]{lng, lat});
                }
            }
        } catch (Exception e) {
            // auth 不可用时该次按「无网点」处理：宁可漏判 POSSIBLE_LOAD，也不误判
            log.warn("[停留上下文] 查询机构类型[{}]失败，本次按无网点处理: {}", orgType, e.getMessage());
        }
    }

    private boolean nearStation(List<double[]> stations, Double centerLng, Double centerLat) {
        if (stations.isEmpty() || centerLng == null || centerLat == null) {
            return false;
        }
        for (double[] station : stations) {
            if (GeoMath.haversineMeters(centerLng, centerLat, station[0], station[1])
                    <= STATION_RADIUS_METERS) {
                return true;
            }
        }
        return false;
    }

    private static boolean within(LocalDateTime time, LocalDateTime start, LocalDateTime end) {
        return time != null && !time.isBefore(start) && !time.isAfter(end);
    }

    private static Double doubleValue(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    private static Double parseCoordinate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            log.debug("[停留上下文] 机构坐标无法解析，已跳过: {}", value);
            return null;
        }
    }
}
