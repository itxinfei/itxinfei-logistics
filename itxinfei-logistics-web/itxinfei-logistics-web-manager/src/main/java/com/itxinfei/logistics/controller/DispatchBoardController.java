package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanSource;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.dispatch.DispatchAssignForm;
import com.itxinfei.logistics.vo.dispatch.DispatchBoardVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 调度一张图聚合 API（FR-04 / DSP-03）
 *
 * <p>《15》§三 后端聚合契约（D-06 拍板）：itxinfei-logistics-dispatch 的调度分类与 DFS 路径规划是内部 Feign、
 * 网关无路由，管理端必须经 {@code itxinfei-logistics-web-manager} 聚合暴露，故本控制器是调度一张图的唯一入口。</p>
 *
 * <p>三个端点：</p>
 * <ol>
 *   <li>{@code POST /dispatch/board/page} 待调度订单 + 可用线路聚合（地图静态要素）</li>
 *   <li>{@code GET  /dispatch/line/{fromId}/{toId}} 线路方案（派单前预览路径）</li>
 *   <li>{@code POST /dispatch/assign} 一键派单（走配载确认链路，容量强校验在 WORK 侧）</li>
 * </ol>
 *
 * <p>车辆实时位置不在本聚合内：前端直连 {@code GET /api/netty-service/trace/latestAll}（itxinfei-logistics-netty 公开端点），
 * 保持定位职责单一，也避免本控制器转发高频轮询。</p>
 */
@Slf4j
@RestController
@Tag(name = "调度一张图API")
@RequestMapping("dispatch")
@RequiredArgsConstructor
public class DispatchBoardController {

    private final OrderFeign orderFeign;
    private final OrgFeign orgFeign;
    private final TransportLineFeign transportLineFeign;
    private final TransportTripsFeign transportTripsFeign;
    private final TruckFeign truckFeign;
    private final TruckTypeFeign truckTypeFeign;
    private final LoadPlanFeign loadPlanFeign;

    /** 线路一次性拉取上限：TransportLineFeign 无起止机构过滤参数，内存过滤前先限流防超大结果集 */
    private static final int LINE_QUERY_LIMIT = 2000;
    /** 批量派单上限（《90》§SPEC-3.5：框选订单上限 50，拖拽离线队列同步共用） */
    public static final int BATCH_ASSIGN_LIMIT = 50;

    @Operation(summary = "调度一张图聚合数据（待调度订单 + 可用线路）")
    @PostMapping("/board/page")
    @SaCheckPermission("dispatch:board:list")
    public DispatchBoardVO board(@RequestParam(name = "currentAgencyId", required = false) String currentAgencyId) {
        DispatchBoardVO vo = new DispatchBoardVO();
        vo.setOrders(loadPendingOrders(currentAgencyId));
        vo.setLines(loadLines());
        DispatchBoardVO.Summary summary = new DispatchBoardVO.Summary();
        summary.setPendingOrderCount(vo.getOrders().size());
        summary.setLineCount(vo.getLines().size());
        summary.setOrgCount((int) vo.getLines().stream()
                .flatMap(line -> Stream.of(line.getStartOrgId(), line.getEndOrgId()))
                .filter(StringUtils::isNotBlank).distinct().count());
        vo.setSummary(summary);
        return vo;
    }

    @Operation(summary = "线路方案（起点机构 → 目的机构的可用线路）")
    @GetMapping("/line/{fromId}/{toId}")
    @SaCheckPermission("dispatch:board:line")
    public List<DispatchBoardVO.Line> line(@PathVariable("fromId") String fromId,
                                           @PathVariable("toId") String toId) {
        if (StringUtils.isBlank(fromId) || StringUtils.isBlank(toId)) {
            return Collections.emptyList();
        }
        return loadLines().stream()
                .filter(line -> Objects.equals(line.getStartOrgId(), fromId)
                        && Objects.equals(line.getEndOrgId(), toId))
                .collect(Collectors.toList());
    }

    /**
     * 一键派单：改造后统一走配载确认链路（WORK confirm 本地事务建运单/任务/关联/方案/清单），
     * 不再保留绕过容量校验的旧建单路径。
     */
    @Operation(summary = "一键派单（走配载确认，容量强校验在 WORK 侧）")
    @PostMapping("/assign")
    @SaCheckPermission("dispatch:board:assign")
    public Object assign(@RequestBody DispatchAssignForm form) {
        if (form == null || form.getOrderIds() == null || form.getOrderIds().isEmpty()) {
            return Result.error(400, "请先选择待调度订单");
        }
        if (StringUtils.isBlank(form.getTruckId())) {
            return Result.error(400, "请选择承运车辆");
        }
        // 车辆存在性校验：避免前端传入已删除车辆导致建出无主运输任务
        TruckDto truck = truckFeign.fineById(form.getTruckId());
        if (truck == null) {
            return Result.error(400, "承运车辆不存在或已停用");
        }

        // 承运司机：车辆必须已绑定司机，否则方案 driver_id 为空 → WORK 不建司机作业单 → 司机端无任务、无法交付
        TransportTripsTruckDriverDto binding = findTruckDriverBinding(form.getTruckId(), form.getTripsId());
        if (binding == null) {
            return Result.error(400, "承运车辆未绑定司机，请先在「车次管理」为该车辆绑定司机与车次");
        }

        List<OrderDTO> orders = ManagerRx.list(orderFeign.findByIds(form.getOrderIds()));
        if (orders.isEmpty()) {
            return Result.error(404, "订单不存在或已变更状态");
        }

        // 起始机构 = 订单当前入库网点；目的机构取该网点第一条启用线路的终点
        String startOrgId = orders.get(0).getCurrentAgencyId();
        DispatchBoardVO.Line matched = loadLines().stream()
                .filter(line -> Objects.equals(line.getStartOrgId(), startOrgId))
                .findFirst().orElse(null);
        if (matched == null) {
            return Result.error(400, "起始网点没有可用线路，请先在「运输线路」维护");
        }

        TruckTypeDto truckType = StringUtils.isBlank(truck.getTruckTypeId())
                ? null : truckTypeFeign.fineById(truck.getTruckTypeId());
        BigDecimal allowableLoad = truck.getAllowableLoad() != null && truck.getAllowableLoad().signum() > 0
                ? truck.getAllowableLoad() : (truckType == null ? null : truckType.getAllowableLoad());
        BigDecimal allowableVolume = truck.getAllowableVolume() != null && truck.getAllowableVolume().signum() > 0
                ? truck.getAllowableVolume() : (truckType == null ? null : truckType.getAllowableVolume());

        LoadPlanConfirmDTO dto = new LoadPlanConfirmDTO();
        dto.setTransportLineId(toLong(matched.getId()));
        dto.setTripsId(StringUtils.isNotBlank(form.getTripsId())
                ? toLong(form.getTripsId()) : toLong(binding.getTransportTripsId()));
        dto.setTruckId(toLong(form.getTruckId()));
        dto.setDriverId(toLong(binding.getUserId()));
        dto.setStartOrgId(toLong(startOrgId));
        dto.setEndOrgId(toLong(matched.getEndOrgId()));
        fillOrgCoordinates(dto, dto.getStartOrgId(), dto.getEndOrgId());
        dto.setSource(LoadPlanSource.MANUAL.getCode());
        dto.setAllowableLoad(allowableLoad);
        dto.setAllowableVolume(allowableVolume);
        dto.setMeasureLong(truckType == null ? null : truckType.getMeasureLong());
        dto.setMeasureWidth(truckType == null ? null : truckType.getMeasureWidth());
        dto.setMeasureHigh(truckType == null ? null : truckType.getMeasureHigh());
        dto.setRemark("调度看板一键派单");

        int seq = 1;
        List<LoadPlanConfirmDTO.Item> items = new ArrayList<>();
        for (OrderDTO order : orders) {
            if (order == null || StringUtils.isBlank(order.getId())) {
                continue;
            }
            OrderCargoDto cargo = order.getOrderCargoDto();
            Integer quantity = cargo == null || cargo.getQuantity() == null ? 0 : cargo.getQuantity();
            // firstPositive 全部为空时返回 null，必须归零：否则下面 signum() 直接 NPE 成 500，
            // 而语义应是"货量缺失"→ 返回 400 提示补齐（与 LoadPlanPreviewService 的 nvl 写法对齐）
            BigDecimal weight = cargo == null ? BigDecimal.ZERO
                    : nvl(firstPositive(cargo.getTotalWeight(), cargo.getWeight()));
            BigDecimal volume = cargo == null ? BigDecimal.ZERO
                    : nvl(firstPositive(cargo.getTotalVolume(), cargo.getVolume()));
            // 前端可以点按钮，但后端必须拦：货量不齐不允许建单，避免带残缺清单的方案进 WORK
            if (quantity <= 0 || weight.signum() <= 0 || volume.signum() <= 0) {
                return Result.error(400, "订单[" + order.getId() + "]件数/重量/体积缺失，请先补录货量");
            }
            LoadPlanConfirmDTO.Item item = new LoadPlanConfirmDTO.Item();
            item.setOrderId(toLong(order.getId()));
            item.setQuantity(quantity);
            item.setWeight(weight);
            item.setVolume(volume);
            item.setLoadSeq(seq++);
            items.add(item);
        }
        if (items.isEmpty()) {
            return Result.error(400, "没有可派单的订单");
        }
        dto.setOrders(items);

        Result result = loadPlanFeign.confirm(dto);
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[DSP] 一键派单失败: truck={}, orders={}, msg={}", form.getTruckId(), items.size(),
                    result == null ? "itxinfei-logistics-work 无响应" : result.get("msg"));
            return result == null ? Result.error("itxinfei-logistics-work 不可用，派单失败") : result;
        }

        // OMS 推进：网点入库(4) → 待装车(5)。自动配载链路在 itxinfei-logistics-dispatch 侧做这一步，管理端手工派单原先漏了，
        // 导致交付时订单仍停在 4，状态机拒绝 4→6（在途），订单永远走不到运输中/签收。
        Long planIdValue = extractLong(result, "id");
        Long taskIdValue = extractLong(result, "taskId");
        for (OrderDTO order : orders) {
            if (order == null || StringUtils.isBlank(order.getId())
                    || !OrderStatus.OUTLETS_WAREHOUSE.getCode().equals(order.getStatus())) {
                continue;
            }
            OrderDTO advance = new OrderDTO();
            advance.setStatus(OrderStatus.FOR_LOADING.getCode());
            OrderDTO advanced = orderFeign.updateById(order.getId(), advance);
            // 失败时 OMS 返回的是 Result 错误体，Feign 会解析成 id 为空的 DTO，不能只看 null
            if (advanced == null || advanced.getId() == null) {
                log.warn("[DSP] 派单后订单状态回写失败，取消方案: plan={}, order={}", planIdValue, order.getId());
                if (planIdValue != null) {
                    loadPlanFeign.cancel(planIdValue, "订单状态回写失败，派单自动取消");
                }
                return Result.error(500, "订单[" + order.getId() + "]状态回写失败，派单已取消");
            }
        }

        // 返回「不含 code 的裸 Map」由 GlobalResponseAdvice 包成 {code,msg,data}：
        // Result 继承 HashMap 且 ok(map) 是扁平 putAll，自带 code 会被 Advice 原样放行，
        // 前端 request.ts 取 body.data 得到 undefined（曾导致提示「生成 0 张运输单」）
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("planId", planIdValue);
        data.put("taskId", taskIdValue);
        data.put("orderCount", items.size());
        data.put("startOrgId", startOrgId);
        data.put("endOrgId", matched.getEndOrgId());
        return data;
    }

    /**
     * 批量派单（《90》§SPEC-3.5 / 《134》AC-3）：供框选批量与拖拽离线队列同步共用。
     *
     * <p>逐条调 {@link #assign} 并单独捕获失败，成功项不因其他项失败回滚；
     * 返回逐条结果清单供前端汇总提示（载重不足 / 车辆冲突 / 超时）。
     * 权限码沿用 {@code dispatch:board:assign}，不自行发明。</p>
     */
    @Operation(summary = "批量派单（上限 50 项，逐条返回成功/失败，不整批回滚）")
    @PostMapping("/assign-batch")
    @SaCheckPermission("dispatch:board:assign")
    public Object assignBatch(@RequestBody List<DispatchAssignForm> forms) {
        if (forms == null || forms.isEmpty()) {
            return Result.error(400, "派单列表不能为空");
        }
        if (forms.size() > BATCH_ASSIGN_LIMIT) {
            return Result.error(400, "单次最多批量派单 " + BATCH_ASSIGN_LIMIT + " 项");
        }
        List<Map<String, Object>> items = new ArrayList<>(forms.size());
        int success = 0;
        int fail = 0;
        for (int i = 0; i < forms.size(); i++) {
            DispatchAssignForm form = forms.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", i);
            item.put("orderIds", form == null ? null : form.getOrderIds());
            item.put("truckId", form == null ? null : form.getTruckId());
            try {
                Object result = assign(form);
                // assign 成功返回不含 code 的裸 Map（由 GlobalResponseAdvice 包壳）；失败返回 Result（含 code != 0）
                if (result instanceof Map<?, ?> resultMap && resultMap.containsKey("code")
                        && !Integer.valueOf(0).equals(resultMap.get("code"))) {
                    item.put("success", false);
                    item.put("error", String.valueOf(resultMap.get("msg")));
                    fail++;
                } else {
                    item.put("success", true);
                    if (result instanceof Map<?, ?> resultMap) {
                        item.put("planId", resultMap.get("planId"));
                        item.put("taskId", resultMap.get("taskId"));
                    }
                    success++;
                }
            } catch (Exception e) {
                log.warn("[DSP] 批量派单第 {} 项异常: {}", i, e.getMessage());
                item.put("success", false);
                item.put("error", e.getMessage());
                fail++;
            }
            items.add(item);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", forms.size());
        data.put("successCount", success);
        data.put("failCount", fail);
        data.put("items", items);
        return data;
    }

    /**
     * 解析车辆绑定司机（车次-车辆-司机关联）。
     * 指定车次时按车次精确匹配，否则取该车辆任一可用绑定；无绑定时返回 null 由调用方拦截。
     */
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
            log.warn("[DSP] 查询车辆司机绑定失败: truck={}, trips={}, err={}", truckId, tripsId, e.getMessage());
            return null;
        }
    }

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

    /**
     * 按起止网点补起终点坐标（《79》卡 H-3 / TRK-04）
     *
     * <p>轨迹消费端判"司机是否已到场"只看 work_task_transport 上的终点坐标，
     * 而 WORK 不持有网点数据访问能力，所以坐标必须由派单方（本 BFF）随配载确认下发。
     * 不补的后果：真实派单出来的任务终点坐标恒为 NULL，到场自动打卡永不触发（只有模拟数据会写）。</p>
     *
     * <p>失败降级：网点未维护坐标或 base 服务抖动只记 warn，不阻断派单。</p>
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
                log.warn("[派单] 目的网点[{}]未维护经纬度，该运输任务的 GPS 到场打卡不会触发", endOrgId);
            }
        } catch (Exception e) {
            log.warn("[派单] 网点坐标补全失败（已降级，不影响建单）: startOrg={}, endOrg={}", startOrgId, endOrgId, e);
        }
    }

    /** OrgDTO 的经纬度是字符串（网点维护时手工录入），解析失败返回 null 走"无坐标"降级 */
    private BigDecimal toDecimal(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            log.warn("[派单] 网点坐标格式非法，忽略: {}", value);
            return null;
        }
    }

    /** 从 WORK Result 的嵌套 data map 中取 Long 字段（Feign 反序列化后为 LinkedHashMap） */
    private Long extractLong(Result result, String key) {
        Object data = result == null ? null : result.get("data");
        if (!(data instanceof Map)) {
            return null;
        }
        Object value = ((Map<?, ?>) data).get(key);
        return value instanceof Number ? ((Number) value).longValue() : null;
    }

    /** 待调度订单（网点入库状态）：经所属网点坐标上地图 */
    private List<DispatchBoardVO.OrderPoint> loadPendingOrders(String currentAgencyId) {
        OrderSearchDTO query = new OrderSearchDTO();
        query.setStatus(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        if (StringUtils.isNotBlank(currentAgencyId)) {
            query.setCurrentAgencyId(currentAgencyId);
        }
        List<OrderDTO> orders = ManagerRx.list(orderFeign.list(query));
        if (orders.isEmpty()) {
            return Collections.emptyList();
        }
        // 机构坐标一次性取，避免每单一次 Feign
        Map<String, OrgDTO> orgMap = orgsById(orders.stream()
                .map(OrderDTO::getCurrentAgencyId)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList()));

        return orders.stream().map(order -> {
            DispatchBoardVO.OrderPoint point = new DispatchBoardVO.OrderPoint();
            point.setId(order.getId());
            point.setOrderNo(order.getId());
            point.setSenderName(order.getSenderName());
            point.setReceiverName(order.getReceiverName());
            point.setCurrentOrgId(order.getCurrentAgencyId());
            OrgDTO org = orgMap.get(order.getCurrentAgencyId());
            if (org != null) {
                point.setCurrentOrgName(org.getName());
                point.setLongitude(org.getLongitude());
                point.setLatitude(org.getLatitude());
            }
            point.setCreateTime(order.getCreateTime() == null ? null : order.getCreateTime().toString());
            // 货物汇总（oms list 已装配）：供前端右栏候选车辆按准载重量做匹配建议
            if (order.getOrderCargoDto() != null) {
                point.setQuantity(order.getOrderCargoDto().getQuantity());
                point.setTotalWeight(order.getOrderCargoDto().getTotalWeight());
                point.setTotalVolume(order.getOrderCargoDto().getTotalVolume());
            }
            return point;
        }).collect(Collectors.toList());
    }

    /** 可用线路（启用状态），附带起止机构名称 */
    private List<DispatchBoardVO.Line> loadLines() {
        List<TransportLineDto> lineDtos = ManagerRx.list(transportLineFeign.findAll(null, null, null));
        if (lineDtos == null || lineDtos.isEmpty()) {
            return Collections.emptyList();
        }
        List<TransportLineDto> limited = lineDtos.size() > LINE_QUERY_LIMIT
                ? lineDtos.subList(0, LINE_QUERY_LIMIT) : lineDtos;
        List<TransportLineDto> enabled = limited.stream()
                .filter(line -> line.getStatus() == null || line.getStatus() == 1)
                .collect(Collectors.toList());

        Map<String, OrgDTO> orgMap = orgsById(enabled.stream()
                .flatMap(line -> Stream.of(line.getStartAgencyId(), line.getEndAgencyId()))
                .filter(StringUtils::isNotBlank).distinct().collect(Collectors.toList()));

        return enabled.stream().map(line -> {
            DispatchBoardVO.Line vo = new DispatchBoardVO.Line();
            vo.setId(line.getId());
            vo.setName(line.getName());
            vo.setStartOrgId(line.getStartAgencyId());
            vo.setEndOrgId(line.getEndAgencyId());
            OrgDTO start = orgMap.get(line.getStartAgencyId());
            OrgDTO end = orgMap.get(line.getEndAgencyId());
            vo.setStartOrgName(start == null ? null : start.getName());
            vo.setEndOrgName(end == null ? null : end.getName());
            if (start != null) {
                vo.setStartOrgLng(start.getLongitude());
                vo.setStartOrgLat(start.getLatitude());
            }
            if (end != null) {
                vo.setEndOrgLng(end.getLongitude());
                vo.setEndOrgLat(end.getLatitude());
            }
            vo.setDistance(line.getDistance());
            vo.setCost(line.getCost());
            vo.setEstimatedTime(line.getEstimatedTime());
            return vo;
        }).collect(Collectors.toList());
    }

    /**
     * 批量取机构并按字符串 id 建索引（前端以字符串传递 id，避免雪花精度问题）。
     *
     * <p>走 {@code OrgFeign.list(ids=...)} 一次远程查完，避免逐个机构 get 的 N+1
     * （线路多时可达数十次调用）；id 为空的项直接跳过，不参与查询。</p>
     */
    private Map<String, OrgDTO> orgsById(List<String> orgIds) {
        Map<String, OrgDTO> map = new LinkedHashMap<>();
        if (orgIds == null || orgIds.isEmpty()) {
            return map;
        }
        List<Long> ids = orgIds.stream().map(this::toLong).filter(Objects::nonNull).distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            return map;
        }
        for (OrgDTO org : ManagerRx.list(orgFeign.list(null, ids, null, null, null))) {
            if (org != null && org.getId() != null) {
                map.put(String.valueOf(org.getId()), org);
            }
        }
        return map;
    }

    /** 外部串统一走 IdUtils：非法返回 null，避免 NFE 落 500 */
    private Long toLong(String value) {
        return IdUtils.parseOrNull(value);
    }
}