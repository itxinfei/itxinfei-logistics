package com.itxinfei.logistics.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanSource;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.feign.DispatchOpsFeign;
import com.itxinfei.logistics.feign.DriverJobFeign;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.util.ManagerRx;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 人工排线 / 波次的整批指派与撤回（FEAT-006 批3）
 *
 * <p>口径（2026-12-20 拍板 {@code opt_new_tables_full}）：一张排线即一波，指派时把排线明细
 * 按 {@code seq} 作为 {@code loadSeq} 灌进配载确认链路，产出配载方案 + 运输任务 + 司机作业单，
 * 并把产出的方案 id / 任务 id 回填排线（{@code disp_route_plan.work_plan_id / work_task_id}）。
 * 司机端任务列表已按 {@code loadSeq} 升序展示，因此顺序天然传导，移动端无需改动。</p>
 *
 * <p>为什么装配放在 BFF 而不是 dispatch：配载确认（WORK）、订单状态回写（OMS）、
 * 司机作业单作废（WORK）分属三个服务，dispatch 模块不持有这些 Feign；管理端既有做法
 * （{@code DispatchBoardController.assign}）就是由 BFF 做编排，本服务沿用同一模式。
 * 重复的少量工具方法（绑定查询、坐标补全等）有意不抽公共类：{@code DispatchBoardController}
 * 已有单测依赖其 7 参构造器，抽公共会破坏编译。</p>
 *
 * <p>失败语义：任一步失败抛 {@link XfException}（HTTP 200 + 业务 code，前端拦截器可见）；
 * 撤回复用「先取消方案 → 再回退订单 → 最后回退排线」的顺序，重试安全。</p>
 */
@Slf4j
@Service
public class RoutePlanAssignService {

    /** 排线状态：草稿（与 disp_route_plan.status 一致；dispatch 无 api 包，常量在此镜像并注明） */
    private static final int PLAN_DRAFT = 1;

    /** 排线状态：已指派 */
    private static final int PLAN_ASSIGNED = 2;

    /** 线路一次性拉取上限：TransportLineFeign.findAll 无起止机构过滤参数，内存过滤前先限流 */
    private static final int LINE_QUERY_LIMIT = 2000;

    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private TransportLineFeign transportLineFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TruckTypeFeign truckTypeFeign;
    @Autowired
    private LoadPlanFeign loadPlanFeign;
    @Autowired
    private DriverJobFeign driverJobFeign;
    @Autowired
    private DispatchOpsFeign dispatchOpsFeign;
    /** 用带 Web 适配的 ObjectMapper：Feign 返回的嵌套 data 是 LinkedHashMap，需走 Jackson 转 DTO */
    @Autowired
    @Qualifier("jackson2ObjectMapper")
    private ObjectMapper objectMapper;

    /**
     * 整批指派：排线（草稿）→ 校验车辆/司机/订单/线路/货量 → 配载确认 → OMS 订单 4→5 → 回填排线为已指派。
     *
     * @param planId  排线id
     * @param truckId 承运车辆id（必填）
     * @param tripsId 车次id（可空，空则用车辆任一可用绑定的车次）
     * @return {planId, workPlanId, taskId, waveNo, orderCount, startOrgId, endOrgId}
     */
    public Map<String, Object> assign(Long planId, String truckId, String tripsId) {
        if (planId == null) {
            throw new XfException("排线id不能为空", 400);
        }
        if (StringUtils.isBlank(truckId)) {
            throw new XfException("请选择承运车辆", 400);
        }
        String truck = truckId.trim();

        Map<?, ?> detail = routePlanDetail(planId);
        PlanView plan = toPlan(detail);
        List<OrderView> orders = toOrders(detail);
        orders.sort(Comparator.comparing(o -> o.getSeq() == null ? Integer.MAX_VALUE : o.getSeq()));
        if (orders.isEmpty()) {
            throw new XfException("排线明细为空，无法指派", 400);
        }
        if (!Integer.valueOf(PLAN_DRAFT).equals(plan.getStatus())) {
            throw new XfException("只有草稿状态的排线才能整批指派，当前状态：" + plan.getStatus(), 400);
        }

        // 车辆存在性：避免为已删除车辆建出无主运输任务
        TruckDto truckDto = truckFeign.fineById(truck);
        if (truckDto == null) {
            throw new XfException("承运车辆不存在或已停用", 400);
        }
        // 承运司机：未绑定司机时 WORK 不建司机作业单 → 司机端无任务、无法交付
        TransportTripsTruckDriverDto binding = findTruckDriverBinding(truck, tripsId);
        if (binding == null) {
            throw new XfException("承运车辆未绑定司机，请先在「车次管理」为该车辆绑定司机与车次", 400);
        }

        List<Long> orderIds = orders.stream()
                .map(OrderView::getOrderId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (orderIds.isEmpty()) {
            throw new XfException("排线明细缺少订单id，请重新生成排线", 400);
        }
        List<OrderDTO> omsOrders = ManagerRx.list(orderFeign.findByIds(
                orderIds.stream().map(String::valueOf).collect(Collectors.toList())));
        if (omsOrders.size() < orderIds.size()) {
            throw new XfException("排线中有订单已被取消或删除，请刷新后重新排线", 404);
        }
        Map<Long, OrderDTO> orderMap = omsOrders.stream()
                .filter(o -> o != null && StringUtils.isNotBlank(o.getId()))
                .collect(Collectors.toMap(o -> toLong(o.getId()), o -> o, (a, b) -> a));

        Long startOrgId = plan.getStartOrgId();
        if (startOrgId == null) {
            OrderDTO first = omsOrders.stream()
                    .filter(o -> StringUtils.isNotBlank(o.getCurrentAgencyId()))
                    .findFirst().orElse(null);
            if (first == null) {
                throw new XfException("排线起始网点为空且订单无当前网点，无法指派", 400);
            }
            startOrgId = toLong(first.getCurrentAgencyId());
        }
        TransportLineDto line = resolveLine(plan, startOrgId);
        if (line == null || line.getId() == null) {
            throw new XfException("起始网点没有可用线路，请先在「运输线路」维护", 400);
        }
        Long endOrgId = toLong(line.getEndAgencyId());
        if (endOrgId == null) {
            endOrgId = plan.getEndOrgId();
        }

        TruckTypeDto truckType = StringUtils.isBlank(truckDto.getTruckTypeId())
                ? null : truckTypeFeign.fineById(truckDto.getTruckTypeId());

        LoadPlanConfirmDTO dto = new LoadPlanConfirmDTO();
        dto.setTransportLineId(toLong(line.getId()));
        dto.setTripsId(StringUtils.isNotBlank(tripsId) ? toLong(tripsId) : toLong(binding.getTransportTripsId()));
        dto.setTruckId(toLong(truck));
        dto.setTruckTypeId(toLong(truckDto.getTruckTypeId()));
        dto.setDriverId(toLong(binding.getUserId()));
        dto.setStartOrgId(startOrgId);
        dto.setEndOrgId(endOrgId);
        fillOrgCoordinates(dto, startOrgId, endOrgId);
        dto.setSource(LoadPlanSource.MANUAL.getCode());
        // 波次号直接用排线编号：一张排线即一波，便于司机端/调度对账
        dto.setWaveNo(plan.getPlanNo());
        dto.setAllowableLoad(firstPositive(truckDto.getAllowableLoad(),
                truckType == null ? null : truckType.getAllowableLoad()));
        dto.setAllowableVolume(firstPositive(truckDto.getAllowableVolume(),
                truckType == null ? null : truckType.getAllowableVolume()));
        dto.setMeasureLong(truckType == null ? null : truckType.getMeasureLong());
        dto.setMeasureWidth(truckType == null ? null : truckType.getMeasureWidth());
        dto.setMeasureHigh(truckType == null ? null : truckType.getMeasureHigh());
        dto.setRemark("人工排线整批指派：" + plan.getPlanNo());

        int position = 0;
        List<LoadPlanConfirmDTO.Item> items = new ArrayList<>();
        for (OrderView orderView : orders) {
            OrderDTO order = orderMap.get(orderView.getOrderId());
            if (order == null) {
                throw new XfException("订单[" + orderView.getOrderNo() + "]不存在，请刷新后重新排线", 404);
            }
            // 只允许对「网点入库」的单做整批指派；其它状态说明排线后订单已变动，整体拒绝让用户重排
            if (!OrderStatus.OUTLETS_WAREHOUSE.getCode().equals(order.getStatus())) {
                throw new XfException("订单[" + order.getId() + "]当前不是网点入库状态，不能整批指派，请重新排线", 400);
            }
            position++;
            OrderCargoDto cargo = order.getOrderCargoDto();
            Integer quantity = cargo == null || cargo.getQuantity() == null ? 0 : cargo.getQuantity();
            BigDecimal weight = cargo == null ? BigDecimal.ZERO
                    : nvl(firstPositive(cargo.getTotalWeight(), cargo.getWeight()));
            BigDecimal volume = cargo == null ? BigDecimal.ZERO
                    : nvl(firstPositive(cargo.getTotalVolume(), cargo.getVolume()));
            if (quantity <= 0 || weight.signum() <= 0 || volume.signum() <= 0) {
                throw new XfException("订单[" + order.getId() + "]件数/重量/体积缺失，请先补录货量", 400);
            }
            LoadPlanConfirmDTO.Item item = new LoadPlanConfirmDTO.Item();
            item.setOrderId(orderView.getOrderId());
            item.setQuantity(quantity);
            item.setWeight(weight);
            item.setVolume(volume);
            // 执行顺序直接取排线 seq（司机端按 loadSeq 升序展示），不再用 1..n 覆盖
            item.setLoadSeq(orderView.getSeq() != null ? orderView.getSeq() : position);
            items.add(item);
        }
        if (items.isEmpty()) {
            throw new XfException("没有可指派的订单", 400);
        }
        dto.setOrders(items);

        Result confirm = loadPlanFeign.confirm(dto);
        if (confirm == null || !Integer.valueOf(0).equals(confirm.get("code"))) {
            String msg = confirm == null ? "itxinfei-logistics-work 不可用，指派失败"
                    : String.valueOf(confirm.get("msg"));
            log.warn("[排线] 整批指派失败: plan={}, truck={}, orders={}, msg={}", planId, truck, items.size(), msg);
            throw new XfException(msg, toInt(confirm == null ? null : confirm.get("code"), 500));
        }
        Long workPlanId = extractLong(confirm, "id");
        Long workTaskId = extractLong(confirm, "taskId");

        // OMS 推进：网点入库(4) → 待装车(5)。与上一步同事务不可能（跨服务），
        // 任一单失败即回滚方案，避免「方案已建但订单没动」导致司机端看得到、OMS 走不动
        for (OrderDTO order : omsOrders) {
            if (order == null || StringUtils.isBlank(order.getId())) {
                continue;
            }
            OrderDTO advance = new OrderDTO();
            advance.setStatus(OrderStatus.FOR_LOADING.getCode());
            OrderDTO updated = orderFeign.updateById(order.getId(), advance);
            if (updated == null || StringUtils.isBlank(updated.getId())) {
                log.warn("[排线] 指派后订单回写失败，回滚方案: workPlan={}, order={}", workPlanId, order.getId());
                if (workPlanId != null) {
                    loadPlanFeign.cancel(workPlanId, "订单状态回写失败，指派自动取消");
                }
                throw new XfException("订单[" + order.getId() + "]状态回写失败，指派已取消", 500);
            }
        }

        // 回填排线产出（排线草稿 → 已指派）。此处失败说明方案/任务已建，
        // 明确提示不要重复指派，由人工在配载方案列表核对处理
        Map<String, Object> backfill = new LinkedHashMap<>();
        backfill.put("workPlanId", workPlanId);
        backfill.put("workTaskId", workTaskId);
        backfill.put("truckId", toLong(truck));
        Result back = dispatchOpsFeign.routePlanAssignStatus(planId, backfill);
        if (back == null || !Integer.valueOf(0).equals(back.get("code"))) {
            log.error("[排线] 配载已建但排线回填失败，需人工核对: plan={}, workPlan={}, workTask={}",
                    planId, workPlanId, workTaskId);
            throw new XfException("配载方案已创建，但排线状态回填失败；请勿重复指派，请在配载方案列表核对后手动处理", 500);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("planId", planId);
        data.put("workPlanId", workPlanId);
        data.put("taskId", workTaskId);
        data.put("waveNo", plan.getPlanNo());
        data.put("orderCount", items.size());
        data.put("startOrgId", startOrgId == null ? null : String.valueOf(startOrgId));
        data.put("endOrgId", endOrgId == null ? null : String.valueOf(endOrgId));
        return data;
    }

    /**
     * 整批撤回：作废司机作业单 → 取消配载方案 → OMS 订单 5→4 → 排线回退草稿。
     *
     * <p>顺序刻意「先清下游、再回排线」，且每步幂等，中途失败后原样重试即可续上。</p>
     *
     * @param planId 排线id
     * @param reason 撤回原因（写进排线备注）
     * @return {planId, workPlanId, taskId}
     */
    public Map<String, Object> withdraw(Long planId, String reason) {
        if (planId == null) {
            throw new XfException("排线id不能为空", 400);
        }
        Map<?, ?> detail = routePlanDetail(planId);
        PlanView plan = toPlan(detail);
        List<OrderView> orders = toOrders(detail);
        if (!Integer.valueOf(PLAN_ASSIGNED).equals(plan.getStatus())) {
            throw new XfException("只有已指派的排线才能整批撤回，当前状态：" + plan.getStatus(), 400);
        }
        Long workPlanId = plan.getWorkPlanId();
        if (workPlanId == null) {
            throw new XfException("该排线没有记录配载方案id，无法自动撤回，请联系管理员在配载方案列表处理", 400);
        }

        LoadPlanDTO workPlan = parseLoadPlan(loadPlanFeign.detail(workPlanId));
        Integer workStatus = workPlan == null ? null : workPlan.getStatus();
        Long taskId = workPlan == null ? null : workPlan.getTaskId();
        if (taskId == null) {
            taskId = plan.getWorkTaskId();
        }
        // 已进入封签/已卸车/已发车的方案不允许撤回：此时司机已在真实作业，撤了会产生悬空任务
        if (workStatus != null && (workStatus == LoadPlanStatus.SEALED.getCode()
                || workStatus == LoadPlanStatus.UNLOADED.getCode()
                || workStatus == LoadPlanStatus.DEPARTED.getCode())) {
            throw new XfException("配载方案已" + LoadPlanStatus.lookup(workStatus).getValue() + "，不能再整批撤回", 400);
        }

        // 1) 司机作业单置「已作废」：work 的 cancel 不删作业单，必须在这里清，否则司机端残留脏任务
        voidDriverJobs(taskId);

        // 2) 取消配载方案（已取消则跳过，保证重试幂等）
        if (workStatus == null || !Integer.valueOf(LoadPlanStatus.CANCELLED.getCode()).equals(workStatus)) {
            Result cancel = loadPlanFeign.cancel(workPlanId, reason);
            if (cancel == null || !Integer.valueOf(0).equals(cancel.get("code"))) {
                String msg = cancel == null ? "itxinfei-logistics-work 不可用" : String.valueOf(cancel.get("msg"));
                throw new XfException("配载方案取消失败：" + msg, 500);
            }
        }

        // 3) OMS 回退：待装车(5) → 网点入库(4)。失败抛异常让人工/重试，
        //    此时方案已取消，重试不会重复取消
        if (!orders.isEmpty()) {
            List<String> ids = orders.stream()
                    .map(OrderView::getOrderId)
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .collect(Collectors.toList());
            List<OrderDTO> omsOrders = ManagerRx.list(orderFeign.findByIds(ids));
            List<String> failed = new ArrayList<>();
            for (OrderDTO order : omsOrders) {
                if (order == null || StringUtils.isBlank(order.getId())) {
                    continue;
                }
                if (!OrderStatus.FOR_LOADING.getCode().equals(order.getStatus())) {
                    continue;
                }
                OrderDTO rollback = new OrderDTO();
                rollback.setStatus(OrderStatus.OUTLETS_WAREHOUSE.getCode());
                OrderDTO updated = orderFeign.updateById(order.getId(), rollback);
                if (updated == null || StringUtils.isBlank(updated.getId())) {
                    failed.add(order.getId());
                }
            }
            if (!failed.isEmpty()) {
                throw new XfException("订单[" + String.join(",", failed) + "]状态回退失败，请稍后重试"
                        + "（配载方案已取消，重试不会重复取消）", 500);
            }
        }

        // 4) 排线侧回退草稿并清空指派产出
        Result withdraw = dispatchOpsFeign.routePlanWithdraw(planId, reason);
        if (withdraw == null || !Integer.valueOf(0).equals(withdraw.get("code"))) {
            String msg = withdraw == null ? "调度服务不可用" : String.valueOf(withdraw.get("msg"));
            throw new XfException("排线状态回退失败：" + msg + "（配载方案已取消，重试本接口即可）", 500);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("planId", planId);
        data.put("workPlanId", workPlanId);
        data.put("taskId", taskId);
        return data;
    }

    // ---------- 读取与解析 ----------

    /** 调 dispatch 详情；data 缺失视为排线不存在 */
    private Map<?, ?> routePlanDetail(Long planId) {
        Result result = dispatchOpsFeign.routePlanDetail(planId);
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof Map)) {
            throw new XfException("排线不存在或已删除", 404);
        }
        return (Map<?, ?>) data;
    }

    private PlanView toPlan(Map<?, ?> detail) {
        Object raw = detail.get("plan");
        PlanView plan = raw == null ? null : objectMapper.convertValue(raw, PlanView.class);
        if (plan == null || plan.getId() == null) {
            throw new XfException("排线不存在或已删除", 404);
        }
        return plan;
    }

    private List<OrderView> toOrders(Map<?, ?> detail) {
        Object raw = detail.get("orders");
        if (raw == null) {
            return new ArrayList<>();
        }
        List<OrderView> orders = objectMapper.convertValue(raw, new TypeReference<List<OrderView>>() {
        });
        return orders == null ? new ArrayList<>() : orders;
    }

    /** WORK detail 的 data 直接就是 LoadPlanDTO 结构 */
    private LoadPlanDTO parseLoadPlan(Result result) {
        Object data = result == null ? null : result.get("data");
        if (data == null) {
            return null;
        }
        try {
            return objectMapper.convertValue(data, LoadPlanDTO.class);
        } catch (IllegalArgumentException e) {
            log.warn("[排线] 配载方案详情解析失败: {}", e.getMessage());
            return null;
        }
    }

    // ---------- 指派辅助 ----------

    /** 解析车辆绑定司机（车次-车辆-司机关联）；指定车次精确匹配，否则取首个含司机的绑定 */
    private TransportTripsTruckDriverDto findTruckDriverBinding(String truckId, String tripsId) {
        try {
            List<TransportTripsTruckDriverDto> bindings = transportTripsFeign.findAllTruckDriverTransportTrips(
                    StringUtils.isBlank(tripsId) ? null : tripsId, truckId, null, null);
            if (bindings == null || bindings.isEmpty()) {
                return null;
            }
            return bindings.stream()
                    .filter(binding -> binding != null && StringUtils.isNotBlank(binding.getUserId()))
                    .findFirst().orElse(null);
        } catch (Exception e) {
            log.warn("[排线] 查询车辆司机绑定失败: truck={}, trips={}, err={}", truckId, tripsId, e.getMessage());
            return null;
        }
    }

    /**
     * 线路解析：优先排线指定的 lineId（存在且启用且起点与起始网点一致），
     * 否则按起始网点匹配首条启用线路。
     */
    private TransportLineDto resolveLine(PlanView plan, Long startOrgId) {
        if (plan.getLineId() != null) {
            TransportLineDto line = transportLineFeign.fineById(String.valueOf(plan.getLineId()));
            if (isEnabled(line) && Objects.equals(line.getStartAgencyId(),
                    startOrgId == null ? null : String.valueOf(startOrgId))) {
                return line;
            }
            log.warn("[排线] 排线指定线路[{}]不可用或与起始网点不符，回落按起始网点匹配", plan.getLineId());
        }
        if (startOrgId == null) {
            return null;
        }
        List<TransportLineDto> lines = ManagerRx.list(transportLineFeign.findAll(null, null, null));
        if (lines.size() > LINE_QUERY_LIMIT) {
            lines = lines.subList(0, LINE_QUERY_LIMIT);
        }
        String start = String.valueOf(startOrgId);
        return lines.stream()
                .filter(this::isEnabled)
                .filter(line -> Objects.equals(line.getStartAgencyId(), start))
                .findFirst().orElse(null);
    }

    private boolean isEnabled(TransportLineDto line) {
        return line != null && (line.getStatus() == null || line.getStatus() == 1);
    }

    /**
     * 按起止网点补起终点坐标（与一键派单同口径）：WORK 不持有网点数据，
     * 而到场自动打卡判的就是任务上的终点坐标，缺失则 GPS 打卡永不触发。
     */
    private void fillOrgCoordinates(LoadPlanConfirmDTO dto, Long startOrgId, Long endOrgId) {
        try {
            if (startOrgId != null) {
                OrgDTO startOrg = orgFeign.get(startOrgId);
                if (startOrg != null) {
                    dto.setPickupLongitude(toDecimal(startOrg.getLongitude()));
                    dto.setPickupLatitude(toDecimal(startOrg.getLatitude()));
                }
            }
            if (endOrgId != null) {
                OrgDTO endOrg = orgFeign.get(endOrgId);
                if (endOrg != null) {
                    dto.setDeliverLongitude(toDecimal(endOrg.getLongitude()));
                    dto.setDeliverLatitude(toDecimal(endOrg.getLatitude()));
                }
            }
            if (dto.getDeliverLongitude() == null || dto.getDeliverLatitude() == null) {
                log.warn("[排线] 目的网点[{}]未维护经纬度，该运输任务的 GPS 到场打卡不会触发", endOrgId);
            }
        } catch (Exception e) {
            log.warn("[排线] 网点坐标补全失败（已降级，不影响指派）: startOrg={}, endOrg={}", startOrgId, endOrgId, e);
        }
    }

    /** 作废该运输任务下仍可作皮的司机作业单（仅 1待执行/2进行中/3改派）；失败只告警不阻断 */
    private void voidDriverJobs(Long taskId) {
        if (taskId == null) {
            log.warn("[排线] 排线未记录运输任务id，跳过司机作业单作废（可能该任务未生成作业单）");
            return;
        }
        try {
            DriverJobDTO query = new DriverJobDTO();
            query.setTaskTransportId(taskId);
            List<DriverJobDTO> jobs = driverJobFeign.findAll(query);
            if (jobs == null || jobs.isEmpty()) {
                return;
            }
            for (DriverJobDTO job : jobs) {
                if (job == null || job.getId() == null || job.getStatus() == null) {
                    continue;
                }
                Integer status = job.getStatus();
                boolean voidable = Objects.equals(status, DriverJobStatus.PENDING.getCode())
                        || Objects.equals(status, DriverJobStatus.PROCESSING.getCode())
                        || Objects.equals(status, DriverJobStatus.REASSIGNED.getCode());
                if (!voidable) {
                    continue;
                }
                DriverJobDTO update = new DriverJobDTO();
                update.setStatus(DriverJobStatus.CANCELLED.getCode());
                try {
                    DriverJobDTO done = driverJobFeign.updateById(job.getId(), update);
                    // 熔断降级同样返回 null，与「确实没有这张作业单」不可区分；留痕便于人工核对
                    if (done == null) {
                        log.warn("[排线] 司机作业单[{}]作废未确认（返回空），请核对：task={}, job={}",
                                job.getId(), taskId, job.getId());
                    }
                } catch (Exception ex) {
                    log.warn("[排线] 司机作业单[{}]作废失败（不阻断撤回）: {}", job.getId(), ex.getMessage());
                }
            }
        } catch (Exception e) {
            log.warn("[排线] 查询/作废司机作业单失败（已降级继续撤回）: task={}, err={}", taskId, e.getMessage());
        }
    }

    // ---------- 小工具 ----------

    /** null 归零，保证后续 signum() 不 NPE */
    private BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal firstPositive(BigDecimal... values) {
        if (values == null) {
            return null;
        }
        for (BigDecimal value : values) {
            if (value != null && value.signum() > 0) {
                return value;
            }
        }
        return null;
    }

    /** OrgDTO 经纬度是字符串（手工录入），解析失败返回 null 走「无坐标」降级 */
    private BigDecimal toDecimal(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            log.warn("[排线] 网点坐标格式非法，忽略: {}", value);
            return null;
        }
    }

    private Long toLong(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 从 Result 的嵌套 data map 中取 Long 字段（Feign 反序列化后为 LinkedHashMap） */
    private Long extractLong(Result result, String key) {
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof Map)) {
            return null;
        }
        Object value = ((Map<?, ?>) data).get(key);
        return value instanceof Number ? ((Number) value).longValue() : null;
    }

    private int toInt(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                // 落到默认值
            }
        }
        return defaultValue;
    }

    /** 排线主表视图（字段名与 dispatch RoutePlanEntity 的 JSON 输出一致） */
    @Data
    private static class PlanView {
        private Long id;
        private String planNo;
        private Long lineId;
        private Long startOrgId;
        private Long endOrgId;
        private Integer status;
        private Integer orderCount;
        private BigDecimal totalDistance;
        private Long assignTruckId;
        private Long workPlanId;
        private Long workTaskId;
        private String remark;
    }

    /** 排线明细视图（字段名与 dispatch RoutePlanOrderEntity 的 JSON 输出一致） */
    @Data
    private static class OrderView {
        private Long id;
        private Long planId;
        private Integer seq;
        private Long orderId;
        private String orderNo;
        private String receiverName;
        private String receiverAddress;
    }
}
