package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.LoadPlanStopDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.SysOrgProjection;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanStop;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanStopOrder;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStopStatus;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanStopMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanStopOrderMapper;
import com.itxinfei.logistics.mapper.SysOrgProjectionMapper;
import com.itxinfei.logistics.service.loadplan.ILoadPlanStopService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 整车多点装卸（FTL-01）实现：停靠序列维护 + 现场按序打卡 + 装载量回写。
 *
 * <p><b>业务口径</b>（需求清单只给出「FTL-01 整车多点装卸」编号，没有更细规格，本实现按
 * 行业通行做法落地，并全部在接口返回与页面文案中写明，便于后续按实际运营调整）：</p>
 * <ol>
 *   <li>一趟车＝一个配载方案＝一条有序停靠序列，{@code seq} 全车唯一、从 1 连续；</li>
 *   <li>停靠点类型：装货 / 卸货 / 同点装卸；同一订单必须先装后卸（装点 seq &lt; 卸点 seq）；</li>
 *   <li>现场按顺序执行：前面还有未完成且未跳过的点时不能完成后面的点；</li>
 *   <li>已完成点的装卸量自动汇总回写方案 {@code loaded_*} / {@code unloaded_*} 与
 *       装载状态、载重利用率，跳点不计入；重算幂等，可反复执行；</li>
 *   <li>已产生打卡记录（status&gt;0）的方案禁止重排序列，避免抹掉现场事实。</li>
 * </ol>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class LoadPlanStopServiceImpl implements ILoadPlanStopService {

    /** 单趟停靠点上限（防呆：超过这个数量现场执行与排线都不现实） */
    private static final int MAX_STOPS = 50;

    @Autowired
    private WorkLoadPlanMapper planMapper;
    @Autowired
    private WorkLoadPlanOrderMapper planOrderMapper;
    @Autowired
    private WorkLoadPlanStopMapper stopMapper;
    @Autowired
    private WorkLoadPlanStopOrderMapper stopOrderMapper;
    @Autowired
    private SysOrgProjectionMapper orgMapper;
    /**
     * 状态流转校验器（全项目唯一状态机真源）。
     *
     * <p>《55》§6.23 FTL-01 规则③：状态机扩展必须走本校验器，禁止在业务层另写状态判断。</p>
     */
    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    // ============================ 查询 ============================

    @Override
    public Map<String, Object> list(Long planId) {
        WorkLoadPlan plan = requirePlan(planId);
        return view(plan);
    }

    // ============================ 生成初始序列 ============================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generate(Long planId, boolean overwrite, Long operatorId) {
        WorkLoadPlan plan = requirePlan(planId);
        assertNotCancelled(plan);

        List<WorkLoadPlanStop> existing = loadStops(planId);
        if (!existing.isEmpty()) {
            boolean touched = existing.stream()
                    .anyMatch(s -> s.getStatus() != null && s.getStatus() > WorkLoadPlanStop.STATUS_PENDING);
            if (touched) {
                throw new XfException("该方案已产生停靠打卡记录，不能再重建停靠序列", 400);
            }
            if (!overwrite) {
                throw new XfException("该方案已有 " + existing.size() + " 个停靠点，重建会覆盖现有序列，请确认后重试", 409);
            }
        }

        List<WorkLoadPlanOrder> rows = loadPlanOrders(planId);
        if (rows.isEmpty()) {
            throw new XfException("该配载方案没有装车清单订单，无法生成停靠点", 400);
        }

        // 一装一卸：装点＝方案起点，卸点＝方案终点，全部订单两点各挂一行
        List<LoadPlanStopDTO> stops = new ArrayList<>();
        stops.add(stopDto(WorkLoadPlanStop.TYPE_PICKUP, plan.getStartOrgId(), null));
        stops.add(stopDto(WorkLoadPlanStop.TYPE_DELIVERY, plan.getEndOrgId(), null));
        for (WorkLoadPlanOrder row : rows) {
            if (row.getOrderId() == null) {
                continue;
            }
            stops.get(0).getItems().add(itemOf(row, WorkLoadPlanStopOrder.ACTION_LOAD));
            stops.get(1).getItems().add(itemOf(row, WorkLoadPlanStopOrder.ACTION_UNLOAD));
        }

        log.info("FTL-01 生成停靠序列 planId={} stops=2 orders={} operator={}", planId, rows.size(), operatorId);
        return persist(plan, stops, operatorId);
    }

    // ============================ 全量保存 ============================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> save(Long planId, List<LoadPlanStopDTO> stops, Long operatorId) {
        WorkLoadPlan plan = requirePlan(planId);
        assertNotCancelled(plan);

        List<WorkLoadPlanStop> existing = loadStops(planId);
        boolean touched = existing.stream()
                .anyMatch(s -> s.getStatus() != null && s.getStatus() > WorkLoadPlanStop.STATUS_PENDING);
        if (touched) {
            throw new XfException("该方案已产生停靠打卡记录，不能重排停靠序列", 400);
        }
        if (stops == null || stops.isEmpty()) {
            throw new XfException("停靠点不能为空", 400);
        }
        if (stops.size() > MAX_STOPS) {
            throw new XfException("单趟停靠点不能超过 " + MAX_STOPS + " 个", 400);
        }
        return persist(plan, stops, operatorId);
    }

    // ============================ 现场打卡 ============================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> arrive(Long planId, Long stopId, String picture, Long operatorId) {
        WorkLoadPlan plan = requirePlan(planId);
        WorkLoadPlanStop stop = requireStop(planId, stopId);
        // 状态机校验：待执行 → 已到达（已到达/已完成/已跳过一律被流转图拒绝）
        assertTransition(stop, LoadPlanStopStatus.ARRIVED);
        LocalDateTime now = LocalDateTime.now();
        stop.setStatus(LoadPlanStopStatus.ARRIVED.getCode());
        stop.setActualArriveTime(now);
        if (StringUtils.isNotBlank(picture)) {
            stop.setArrivePicture(picture.trim());
        }
        stop.setOperatorId(operatorId);
        stop.setUpdateBy(operatorId);
        stop.setUpdateTime(now);
        stopMapper.updateById(stop);
        log.info("FTL-01 到达打卡 planId={} stopId={} seq={} operator={}", planId, stopId, stop.getSeq(), operatorId);
        return view(plan);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> complete(Long planId, Long stopId, String picture, Long operatorId) {
        WorkLoadPlan plan = requirePlan(planId);
        WorkLoadPlanStop stop = requireStop(planId, stopId);
        int current = stop.getStatus() == null ? LoadPlanStopStatus.PENDING.getCode() : stop.getStatus();
        // 状态机校验：已完成/已跳过是终态，流转图里没有它们，直接拒绝
        if (current == LoadPlanStopStatus.DONE.getCode() || current == LoadPlanStopStatus.SKIPPED.getCode()) {
            throw new XfException("该停靠点当前状态为「" + LoadPlanStopStatus.label(current) + "」，不能重复完成", 400);
        }
        // 顺序约束：前面还有未完成且未跳过的点时不许跳着完成
        WorkLoadPlanStop blocking = firstUnfinishedBefore(planId, stop.getSeq());
        if (blocking != null) {
            throw new XfException("请先完成或跳过第 " + blocking.getSeq() + " 个停靠点（"
                    + orgLabel(blocking) + "），当前点是第 " + stop.getSeq() + " 个", 400);
        }

        LocalDateTime now = LocalDateTime.now();
        // 未到达直接完成：先补一次「待执行 → 已到达」，再走「已到达 → 已完成」，两步都过校验器
        if (current == LoadPlanStopStatus.PENDING.getCode()) {
            assertTransition(stop, LoadPlanStopStatus.ARRIVED);
            stop.setStatus(LoadPlanStopStatus.ARRIVED.getCode());
        }
        // 到达时间兜底：正常路径由到达打卡写入；这里补的是历史数据缺时间的情况
        if (stop.getActualArriveTime() == null) {
            stop.setActualArriveTime(now);
        }
        assertTransition(stop, LoadPlanStopStatus.DONE);
        stop.setStatus(LoadPlanStopStatus.DONE.getCode());
        stop.setActualLeaveTime(now);
        if (StringUtils.isNotBlank(picture)) {
            stop.setLeavePicture(picture.trim());
        }
        stop.setOperatorId(operatorId);
        stop.setUpdateBy(operatorId);
        stop.setUpdateTime(now);
        stopMapper.updateById(stop);

        recalcPlanTotals(plan, operatorId);
        log.info("FTL-01 完成打卡 planId={} stopId={} seq={} type={} operator={}",
                planId, stopId, stop.getSeq(), stop.getStopType(), operatorId);
        return view(requirePlan(planId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> skip(Long planId, Long stopId, String reason, Long operatorId) {
        if (reason == null || reason.isBlank()) {
            throw new XfException("跳过停靠点必须填写原因", 400);
        }
        WorkLoadPlan plan = requirePlan(planId);
        WorkLoadPlanStop stop = requireStop(planId, stopId);
        // 状态机校验：待执行/已到达 → 已跳过；已完成/已跳过是终态，流转图会拒绝
        assertTransition(stop, LoadPlanStopStatus.SKIPPED);
        LocalDateTime now = LocalDateTime.now();
        stop.setStatus(LoadPlanStopStatus.SKIPPED.getCode());
        stop.setSkipReason(reason.trim());
        stop.setActualLeaveTime(now);
        stop.setOperatorId(operatorId);
        stop.setUpdateBy(operatorId);
        stop.setUpdateTime(now);
        stopMapper.updateById(stop);

        recalcPlanTotals(plan, operatorId);
        log.info("FTL-01 跳过停靠点 planId={} stopId={} seq={} reason={} operator={}",
                planId, stopId, stop.getSeq(), reason, operatorId);
        return view(requirePlan(planId));
    }

    // ============================ 内部：校验与落库 ============================

    /**
     * 状态流转合法性断言（《55》§6.23 FTL-01 规则③：统一走状态机真源）。
     *
     * <p>非法流转一律拒绝并给出中文提示，此处不另写状态判断分支。</p>
     */
    private void assertTransition(WorkLoadPlanStop stop, LoadPlanStopStatus target) {
        int current = stop.getStatus() == null ? LoadPlanStopStatus.PENDING.getCode() : stop.getStatus();
        if (!stateTransitionValidator.validateLoadPlanStopTransition(current, target.getCode())) {
            throw new XfException("该停靠点当前状态为「" + LoadPlanStopStatus.label(current)
                    + "」，不能流转到「" + target.getValue() + "」", 400);
        }
    }

    /** 校验入参 + 软删旧序列 + 落新序列，返回视图（generate 与 save 共用） */
    private Map<String, Object> persist(WorkLoadPlan plan, List<LoadPlanStopDTO> stops, Long operatorId) {
        Long planId = plan.getId();
        // 机构名补全：生成序列只有 orgId、前端也可能只传 orgId，落库前统一补名称
        fillOrgNames(stops);
        Map<Long, WorkLoadPlanOrder> orderIndex = new HashMap<>();
        for (WorkLoadPlanOrder row : loadPlanOrders(planId)) {
            if (row.getOrderId() != null) {
                orderIndex.putIfAbsent(row.getOrderId(), row);
            }
        }

        // ① 规范化 seq（按提交顺序 1..N）与类型校验
        int seq = 1;
        for (LoadPlanStopDTO dto : stops) {
            dto.setSeq(seq++);
            if (dto.getStopType() == null
                    || (dto.getStopType() != WorkLoadPlanStop.TYPE_PICKUP
                    && dto.getStopType() != WorkLoadPlanStop.TYPE_DELIVERY
                    && dto.getStopType() != WorkLoadPlanStop.TYPE_BOTH)) {
                throw new XfException("第 " + dto.getSeq() + " 个停靠点类型非法（1装货 2卸货 3装卸）", 400);
            }
            if (dto.getItems() != null) {
                dto.getItems().removeIf(i -> i == null || i.getOrderId() == null);
            }
            if (dto.getItems() == null || dto.getItems().isEmpty()) {
                throw new XfException("第 " + dto.getSeq() + " 个停靠点没有装卸明细", 400);
            }
            for (LoadPlanStopDTO.Item item : dto.getItems()) {
                if (item.getAction() == null
                        || (item.getAction() != WorkLoadPlanStopOrder.ACTION_LOAD
                        && item.getAction() != WorkLoadPlanStopOrder.ACTION_UNLOAD)) {
                    throw new XfException("第 " + dto.getSeq() + " 个停靠点的订单 " + item.getOrderId()
                            + " 装卸动作非法（1装货 2卸货）", 400);
                }
                if (dto.getStopType() == WorkLoadPlanStop.TYPE_PICKUP
                        && item.getAction() != WorkLoadPlanStopOrder.ACTION_LOAD) {
                    throw new XfException("第 " + dto.getSeq() + " 个是装货点，不能出现卸货动作", 400);
                }
                if (dto.getStopType() == WorkLoadPlanStop.TYPE_DELIVERY
                        && item.getAction() != WorkLoadPlanStopOrder.ACTION_UNLOAD) {
                    throw new XfException("第 " + dto.getSeq() + " 个是卸货点，不能出现装货动作", 400);
                }
                WorkLoadPlanOrder row = orderIndex.get(item.getOrderId());
                if (row == null) {
                    throw new XfException("订单 " + item.getOrderId() + " 不在该配载方案的装车清单里", 400);
                }
                if (item.getTransportOrderId() == null) {
                    item.setTransportOrderId(row.getTransportOrderId());
                }
                fillMetric(item, row);
            }
        }

        // ② 装点必须早于卸点，且每单两个动作都存在
        Map<Long, Integer> loadSeqOf = new HashMap<>();
        Map<Long, Integer> unloadSeqOf = new HashMap<>();
        for (LoadPlanStopDTO dto : stops) {
            for (LoadPlanStopDTO.Item item : dto.getItems()) {
                if (item.getAction() == WorkLoadPlanStopOrder.ACTION_LOAD) {
                    if (loadSeqOf.putIfAbsent(item.getOrderId(), dto.getSeq()) != null) {
                        throw new XfException("订单 " + item.getOrderId() + " 有多个装货点，一单只能装一次", 400);
                    }
                } else {
                    if (unloadSeqOf.putIfAbsent(item.getOrderId(), dto.getSeq()) != null) {
                        throw new XfException("订单 " + item.getOrderId() + " 有多个卸货点，一单只能卸一次", 400);
                    }
                }
            }
        }
        for (Long orderId : loadSeqOf.keySet()) {
            Integer unloadSeq = unloadSeqOf.get(orderId);
            if (unloadSeq == null) {
                throw new XfException("订单 " + orderId + " 没有卸货停靠点", 400);
            }
            if (loadSeqOf.get(orderId) >= unloadSeq) {
                throw new XfException("订单 " + orderId + " 的装货点（第 " + loadSeqOf.get(orderId)
                        + " 个）必须早于卸货点（第 " + unloadSeq + " 个）", 400);
            }
        }
        for (Long orderId : unloadSeqOf.keySet()) {
            if (!loadSeqOf.containsKey(orderId)) {
                throw new XfException("订单 " + orderId + " 没有装货停靠点", 400);
            }
        }

        // ③ 装货合计重量不得超过允许载重
        BigDecimal loadWeight = BigDecimal.ZERO;
        for (LoadPlanStopDTO dto : stops) {
            for (LoadPlanStopDTO.Item item : dto.getItems()) {
                if (item.getAction() == WorkLoadPlanStopOrder.ACTION_LOAD) {
                    loadWeight = loadWeight.add(item.getWeight() == null ? BigDecimal.ZERO : item.getWeight());
                }
            }
        }
        BigDecimal allowable = plan.getAllowableLoad();
        if (allowable != null && allowable.signum() > 0 && loadWeight.compareTo(allowable) > 0) {
            throw new XfException("装货合计 " + plain(loadWeight) + "kg 超过允许载重 " + plain(allowable)
                    + "kg，请调整停靠点上的订单", 400);
        }

        // ④ 软删旧序列 + 重建
        stopMapper.delete(new LambdaQueryWrapper<WorkLoadPlanStop>().eq(WorkLoadPlanStop::getPlanId, planId));
        stopOrderMapper.delete(new LambdaQueryWrapper<WorkLoadPlanStopOrder>()
                .eq(WorkLoadPlanStopOrder::getPlanId, planId));

        LocalDateTime now = LocalDateTime.now();
        for (LoadPlanStopDTO dto : stops) {
            WorkLoadPlanStop stop = new WorkLoadPlanStop();
            stop.setPlanId(planId);
            stop.setSeq(dto.getSeq());
            stop.setStopType(dto.getStopType());
            stop.setOrgId(dto.getOrgId());
            stop.setOrgName(dto.getOrgName());
            stop.setAddress(dto.getAddress());
            stop.setContactName(dto.getContactName());
            stop.setContactPhone(dto.getContactPhone());
            stop.setPlanArriveTime(dto.getPlanArriveTime());
            stop.setStatus(WorkLoadPlanStop.STATUS_PENDING);
            stop.setRemark(dto.getRemark());
            stop.setCreateBy(operatorId);
            stop.setUpdateBy(operatorId);
            stop.setCreateTime(now);
            stop.setUpdateTime(now);
            stopMapper.insert(stop);

            for (LoadPlanStopDTO.Item item : dto.getItems()) {
                WorkLoadPlanStopOrder row = new WorkLoadPlanStopOrder();
                row.setPlanId(planId);
                row.setStopId(stop.getId());
                row.setOrderId(item.getOrderId());
                row.setTransportOrderId(item.getTransportOrderId());
                row.setAction(item.getAction());
                row.setQuantity(item.getQuantity());
                row.setWeight(item.getWeight());
                row.setVolume(item.getVolume());
                row.setCreateBy(operatorId);
                row.setUpdateBy(operatorId);
                row.setCreateTime(now);
                row.setUpdateTime(now);
                stopOrderMapper.insert(row);
            }
        }

        // ⑤ 序列变化后装载量按「已完成点」重算（新序列都待执行，合计归零）
        recalcPlanTotals(plan, operatorId);
        log.info("FTL-01 保存停靠序列 planId={} stops={} loadWeight={} operator={}",
                planId, stops.size(), strip(loadWeight), operatorId);
        return view(requirePlan(planId));
    }

    /** 件重体留空时回落装车清单的计划量，保证停靠点汇总可直接现场点数 */
    private void fillMetric(LoadPlanStopDTO.Item item, WorkLoadPlanOrder row) {
        if (item.getQuantity() == null || item.getQuantity() <= 0) {
            item.setQuantity(row.getPlannedQuantity());
        }
        if (item.getWeight() == null || item.getWeight().signum() <= 0) {
            item.setWeight(row.getPlannedWeight());
        }
        if (item.getVolume() == null || item.getVolume().signum() <= 0) {
            item.setVolume(row.getPlannedVolume());
        }
    }

    // ============================ 内部：装载量回写 ============================

    /**
     * 按「已完成」的停靠点重算方案装载/卸货汇总（幂等）。
     *
     * <p>刷新 {@code loaded_quantity/weight/volume}、{@code unloaded_quantity}、装载状态
     * （1空载 2半载 3满载）与载重/容积利用率；跳点不计入。卸载量取该点卸货明细的件重体。</p>
     */
    private void recalcPlanTotals(WorkLoadPlan plan, Long operatorId) {
        Long planId = plan.getId();
        List<WorkLoadPlanStop> stops = loadStops(planId);
        Set<Long> doneIds = new java.util.HashSet<>();
        for (WorkLoadPlanStop s : stops) {
            if (s.getStatus() != null && s.getStatus() == WorkLoadPlanStop.STATUS_DONE) {
                doneIds.add(s.getId());
            }
        }

        int loadQty = 0;
        int unloadQty = 0;
        BigDecimal loadWeight = BigDecimal.ZERO;
        BigDecimal loadVolume = BigDecimal.ZERO;
        List<WorkLoadPlanStopOrder> rows = loadStopOrders(planId);
        for (WorkLoadPlanStopOrder row : rows) {
            if (!doneIds.contains(row.getStopId())) {
                continue;
            }
            if (row.getAction() != null && row.getAction() == WorkLoadPlanStopOrder.ACTION_LOAD) {
                loadQty += row.getQuantity() == null ? 0 : row.getQuantity();
                loadWeight = loadWeight.add(nullSafe(row.getWeight()));
                loadVolume = loadVolume.add(nullSafe(row.getVolume()));
            } else if (row.getAction() != null && row.getAction() == WorkLoadPlanStopOrder.ACTION_UNLOAD) {
                unloadQty += row.getQuantity() == null ? 0 : row.getQuantity();
            }
        }

        plan.setLoadedQuantity(loadQty);
        plan.setLoadedWeight(loadWeight);
        plan.setLoadedVolume(loadVolume);
        plan.setUnloadedQuantity(unloadQty);

        // 装载状态：0 件空载；达到计划装载量或载重上限视为满载；其余半载
        int loadingStatus = loadQty <= 0 ? 1
                : (reachedFull(loadWeight, plan) ? 3 : 2);
        plan.setLoadingStatus(loadingStatus);

        BigDecimal allowable = plan.getAllowableLoad();
        if (allowable != null && allowable.signum() > 0) {
            plan.setWeightUtilization(loadWeight.multiply(BigDecimal.valueOf(100))
                    .divide(allowable, 1, RoundingMode.HALF_UP));
        }
        BigDecimal allowableVolume = plan.getAllowableVolume();
        if (allowableVolume != null && allowableVolume.signum() > 0) {
            plan.setVolumeUtilization(loadVolume.multiply(BigDecimal.valueOf(100))
                    .divide(allowableVolume, 1, RoundingMode.HALF_UP));
        }
        plan.setUpdateBy(operatorId);
        plan.setUpdateTime(LocalDateTime.now());
        planMapper.updateById(plan);
    }

    private boolean reachedFull(BigDecimal loadWeight, WorkLoadPlan plan) {
        BigDecimal planned = plan.getPlannedWeight();
        if (planned != null && planned.signum() > 0 && loadWeight.compareTo(planned) >= 0) {
            return true;
        }
        BigDecimal allowable = plan.getAllowableLoad();
        return allowable != null && allowable.signum() > 0 && loadWeight.compareTo(allowable) >= 0;
    }

    // ============================ 内部：视图组装 ============================

    private Map<String, Object> view(WorkLoadPlan plan) {
        Long planId = plan.getId();
        List<WorkLoadPlanStop> stops = loadStops(planId);
        List<WorkLoadPlanStopOrder> rows = loadStopOrders(planId);

        Map<Long, WorkLoadPlanOrder> orderIndex = new HashMap<>();
        for (WorkLoadPlanOrder row : loadPlanOrders(planId)) {
            if (row.getOrderId() != null) {
                orderIndex.putIfAbsent(row.getOrderId(), row);
            }
        }
        Map<Long, List<WorkLoadPlanStopOrder>> byStop = new LinkedHashMap<>();
        for (WorkLoadPlanStopOrder row : rows) {
            byStop.computeIfAbsent(row.getStopId(), k -> new ArrayList<>()).add(row);
        }

        List<Map<String, Object>> stopViews = new ArrayList<>();
        int done = 0;
        int skipped = 0;
        Integer currentSeq = null;
        BigDecimal doneLoadWeight = BigDecimal.ZERO;
        BigDecimal doneLoadVolume = BigDecimal.ZERO;
        int doneLoadQty = 0;
        int doneUnloadQty = 0;

        for (WorkLoadPlanStop stop : stops) {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("id", stop.getId());
            vo.put("seq", stop.getSeq());
            vo.put("stopType", stop.getStopType());
            vo.put("stopTypeText", stopTypeText(stop.getStopType()));
            vo.put("orgId", stop.getOrgId());
            vo.put("orgName", orgLabel(stop));
            vo.put("address", stop.getAddress());
            vo.put("contactName", stop.getContactName());
            vo.put("contactPhone", stop.getContactPhone());
            vo.put("planArriveTime", stop.getPlanArriveTime());
            vo.put("actualArriveTime", stop.getActualArriveTime());
            vo.put("actualLeaveTime", stop.getActualLeaveTime());
            vo.put("arrivePicture", stop.getArrivePicture());
            vo.put("leavePicture", stop.getLeavePicture());
            vo.put("status", stop.getStatus());
            vo.put("statusText", statusText(stop.getStatus()));
            vo.put("skipReason", stop.getSkipReason());
            vo.put("remark", stop.getRemark());

            List<Map<String, Object>> items = new ArrayList<>();
            int loadQty = 0;
            int unloadQty = 0;
            BigDecimal loadWeight = BigDecimal.ZERO;
            BigDecimal loadVolume = BigDecimal.ZERO;
            for (WorkLoadPlanStopOrder row : byStop.getOrDefault(stop.getId(), List.of())) {
                Map<String, Object> item = new LinkedHashMap<>();
                WorkLoadPlanOrder order = orderIndex.get(row.getOrderId());
                item.put("orderId", row.getOrderId());
                item.put("transportOrderId", row.getTransportOrderId());
                item.put("cargoName", order == null ? null : order.getCargoName());
                item.put("action", row.getAction());
                item.put("actionText", actionText(row.getAction()));
                item.put("quantity", row.getQuantity());
                item.put("weight", row.getWeight());
                item.put("volume", row.getVolume());
                items.add(item);
                if (row.getAction() != null && row.getAction() == WorkLoadPlanStopOrder.ACTION_LOAD) {
                    loadQty += row.getQuantity() == null ? 0 : row.getQuantity();
                    loadWeight = loadWeight.add(nullSafe(row.getWeight()));
                    loadVolume = loadVolume.add(nullSafe(row.getVolume()));
                } else if (row.getAction() != null && row.getAction() == WorkLoadPlanStopOrder.ACTION_UNLOAD) {
                    unloadQty += row.getQuantity() == null ? 0 : row.getQuantity();
                }
            }
            vo.put("items", items);
            vo.put("itemCount", items.size());
            vo.put("loadQuantity", loadQty);
            vo.put("loadWeight", strip(loadWeight));
            vo.put("loadVolume", strip(loadVolume));
            vo.put("unloadQuantity", unloadQty);
            stopViews.add(vo);

            int status = stop.getStatus() == null ? WorkLoadPlanStop.STATUS_PENDING : stop.getStatus();
            if (status == WorkLoadPlanStop.STATUS_DONE) {
                done++;
                doneLoadQty += loadQty;
                doneLoadWeight = doneLoadWeight.add(loadWeight);
                doneLoadVolume = doneLoadVolume.add(loadVolume);
                doneUnloadQty += unloadQty;
            } else if (status == WorkLoadPlanStop.STATUS_SKIPPED) {
                skipped++;
            } else if (currentSeq == null) {
                currentSeq = stop.getSeq();
            }
        }

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("planId", planId);
        vo.put("planNo", plan.getPlanNo());
        vo.put("planStatus", plan.getStatus());
        vo.put("startOrgId", plan.getStartOrgId());
        vo.put("endOrgId", plan.getEndOrgId());
        vo.put("allowableLoad", strip(plan.getAllowableLoad()));
        vo.put("allowableVolume", strip(plan.getAllowableVolume()));
        vo.put("stops", stopViews);
        vo.put("totalStops", stopViews.size());
        vo.put("stopsEmpty", stopViews.isEmpty());
        vo.put("doneCount", done);
        vo.put("skippedCount", skipped);
        vo.put("pendingCount", stopViews.size() - done - skipped);
        vo.put("currentSeq", currentSeq);
        vo.put("allFinished", !stopViews.isEmpty() && done + skipped == stopViews.size());
        vo.put("loadedQuantity", doneLoadQty);
        vo.put("loadedWeight", strip(doneLoadWeight));
        vo.put("loadedVolume", strip(doneLoadVolume));
        vo.put("unloadedQuantity", doneUnloadQty);
        return vo;
    }

    // ============================ 内部：基础查询与断言 ============================

    private WorkLoadPlan requirePlan(Long planId) {
        if (planId == null) {
            throw new XfException("配载方案ID不能为空", 400);
        }
        WorkLoadPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw new XfException("配载方案不存在：" + planId, 404);
        }
        return plan;
    }

    private void assertNotCancelled(WorkLoadPlan plan) {
        if (plan.getStatus() != null && plan.getStatus() == WorkLoadPlan.STATUS_CANCELLED) {
            throw new XfException("配载方案已取消，不能维护停靠点", 400);
        }
    }

    private WorkLoadPlanStop requireStop(Long planId, Long stopId) {
        if (stopId == null) {
            throw new XfException("停靠点ID不能为空", 400);
        }
        WorkLoadPlanStop stop = stopMapper.selectById(stopId);
        if (stop == null || !planId.equals(stop.getPlanId())) {
            throw new XfException("停靠点不存在或不属于该配载方案：" + stopId, 404);
        }
        return stop;
    }

    /** 返回 seq 小于当前点、且仍处于待执行/已到达的第一个点（顺序执行的阻断点） */
    private WorkLoadPlanStop firstUnfinishedBefore(Long planId, Integer seq) {
        for (WorkLoadPlanStop s : loadStops(planId)) {
            if (s.getSeq() == null || seq == null || s.getSeq() >= seq) {
                continue;
            }
            int status = s.getStatus() == null ? WorkLoadPlanStop.STATUS_PENDING : s.getStatus();
            if (status == WorkLoadPlanStop.STATUS_PENDING || status == WorkLoadPlanStop.STATUS_ARRIVED) {
                return s;
            }
        }
        return null;
    }

    private List<WorkLoadPlanStop> loadStops(Long planId) {
        return stopMapper.selectList(new LambdaQueryWrapper<WorkLoadPlanStop>()
                .eq(WorkLoadPlanStop::getPlanId, planId)
                .orderByAsc(WorkLoadPlanStop::getSeq)
                .orderByAsc(WorkLoadPlanStop::getId));
    }

    private List<WorkLoadPlanStopOrder> loadStopOrders(Long planId) {
        return stopOrderMapper.selectList(new LambdaQueryWrapper<WorkLoadPlanStopOrder>()
                .eq(WorkLoadPlanStopOrder::getPlanId, planId)
                .orderByAsc(WorkLoadPlanStopOrder::getStopId)
                .orderByAsc(WorkLoadPlanStopOrder::getId));
    }

    private List<WorkLoadPlanOrder> loadPlanOrders(Long planId) {
        return planOrderMapper.selectList(new LambdaQueryWrapper<WorkLoadPlanOrder>()
                .eq(WorkLoadPlanOrder::getPlanId, planId)
                .orderByAsc(WorkLoadPlanOrder::getLoadSeq)
                .orderByAsc(WorkLoadPlanOrder::getId));
    }

    // ============================ 内部：小工具 ============================

    private LoadPlanStopDTO stopDto(int stopType, Long orgId, String orgName) {
        LoadPlanStopDTO dto = new LoadPlanStopDTO();
        dto.setStopType(stopType);
        dto.setOrgId(orgId);
        dto.setOrgName(orgName);
        dto.setItems(new ArrayList<>());
        return dto;
    }

    /**
     * 停靠点机构名补全。
     *
     * <p>生成序列时只有 {@code orgId}，前端增点时也可能只传 id；落库前按 sys_org 只读投影补名称，
     * 否则详情页与现场打卡提示会把机构显示成「机构 202」这种编码。查不到或查询异常时保留兜底文案，
     * 不影响排线与打卡主流程。</p>
     */
    private void fillOrgNames(List<LoadPlanStopDTO> stops) {
        Set<Long> need = new java.util.LinkedHashSet<>();
        for (LoadPlanStopDTO dto : stops) {
            if (dto.getOrgId() != null && (dto.getOrgName() == null || dto.getOrgName().isBlank())) {
                need.add(dto.getOrgId());
            }
        }
        if (need.isEmpty()) {
            return;
        }
        Map<Long, String> names = new HashMap<>();
        try {
            for (SysOrgProjection org : orgMapper.selectBatchIds(need)) {
                if (org != null && org.getId() != null && org.getName() != null && !org.getName().isBlank()) {
                    names.put(org.getId(), org.getName());
                }
            }
        } catch (Exception e) {
            log.warn("FTL-01 停靠点机构名补全失败，保留机构编码兜底：{}", e.getMessage());
        }
        for (LoadPlanStopDTO dto : stops) {
            if (dto.getOrgId() != null && (dto.getOrgName() == null || dto.getOrgName().isBlank())) {
                String name = names.get(dto.getOrgId());
                if (name != null) {
                    dto.setOrgName(name);
                }
            }
        }
    }

    private LoadPlanStopDTO.Item itemOf(WorkLoadPlanOrder row, int action) {
        LoadPlanStopDTO.Item item = new LoadPlanStopDTO.Item();
        item.setOrderId(row.getOrderId());
        item.setTransportOrderId(row.getTransportOrderId());
        item.setAction(action);
        item.setQuantity(row.getPlannedQuantity());
        item.setWeight(row.getPlannedWeight());
        item.setVolume(row.getPlannedVolume());
        return item;
    }

    private String orgLabel(WorkLoadPlanStop stop) {
        if (stop.getOrgName() != null && !stop.getOrgName().isBlank()) {
            return stop.getOrgName();
        }
        return stop.getOrgId() == null ? "未指定机构" : "机构 " + stop.getOrgId();
    }

    private String stopTypeText(Integer type) {
        if (type == null) {
            return "未知";
        }
        return switch (type) {
            case WorkLoadPlanStop.TYPE_PICKUP -> "装货";
            case WorkLoadPlanStop.TYPE_DELIVERY -> "卸货";
            case WorkLoadPlanStop.TYPE_BOTH -> "装卸";
            default -> "未知";
        };
    }

    private String statusText(Integer status) {
        return LoadPlanStopStatus.label(status);
    }

    private String actionText(Integer action) {
        if (action == null) {
            return "未知";
        }
        return action == WorkLoadPlanStopOrder.ACTION_LOAD ? "装货" : "卸货";
    }

    private BigDecimal nullSafe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** 去掉 BigDecimal 无意义的尾零，便于页面展示；负 scale 先归零，避免序列化成 6E+3 这类科学计数 */
    private BigDecimal strip(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    /** 面向人的数值文本（错误提示用）：普通十进制、无科学计数 */
    private String plain(BigDecimal value) {
        BigDecimal stripped = strip(value);
        return stripped == null ? "-" : stripped.toPlainString();
    }
}
