package com.itxinfei.logistics.service.impl;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.OrderClassifyDTO;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.EntCoordSyncJob;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.entity.OrderClassifyEntity;
import com.itxinfei.logistics.entity.OrderClassifyOrderEntity;
import com.itxinfei.logistics.common.pay.PayGate;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.common.operationlog.OperLogRecorder;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.feign.CustomerCreditLimitFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.future.XfCompletableFuture;
import com.itxinfei.logistics.service.IOrderClassifyOrderService;
import com.itxinfei.logistics.service.IOrderClassifyService;
import com.itxinfei.logistics.service.ITaskOrderClassifyService;
import com.itxinfei.logistics.utils.IdConvert;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * 订单分类实现类
 *
 * <p>性能/事务安全改造（长事务风险治理）：
 * 原 {@code execute} 带 {@code @Transactional}，在流内对每个订单<b>同步</b>调用百度地图 HTTP 与
 * 逐单 {@code areaFeign} 查区划，单机构百单级会把数据库事务持锁时间拉到分钟级，威胁库整体可用性。</p>
 *
 * <p>改造要点：
 * 1. 将"拉订单 + 拼地址/调地图（全部远程/外网调用）"从事务中移出，仅分类结果落库保持事务；
 * 2. {@code execute} 入口一次性扫描本批所有订单涉及的省/市/区 id，批量调用一次 {@code areaFeign}
 *    （{@code XfCompletableFuture.areaMapFuture}）拿到 {@code Map<Long, AreaDTO>} 并透传进拼地址逻辑，
 *    删除内部逐单 {@code .get()} 阻塞远程查；
 * 3. 给百度地理编码（地址→坐标）与反向地理编码（坐标→区划）加 10 分钟 TTL 的本地缓存，
 *    同一地址/坐标在缓存命中时不再发起外网 HTTP，彻底消除事务内对百度地图的外网阻塞。
 * 输入→输出语义保持等价。</p>
 */
@Service
@Slf4j
@SuppressWarnings({"rawtypes", "unchecked"})
public class TaskOrderClassifyServiceImpl implements ITaskOrderClassifyService {

    /** 付款方式：1=预结（预付），镜像 PayGate 口径（common 的常量私有） */
    private static final int PAYMENT_METHOD_PREPAID = 1;

    /**
     * ORD-05 合单任务模式配置键（《82》§PRD-7 决策 2）：
     * single=合并组只建 1 个任务（默认，本组件实现）；perWaybill=一单一任务（改造前行为）。
     */
    private static final String CONFIG_WAYBILL_MERGE_TASK_MODE = "waybill.merge.task.mode";

    /** single 模式取值 */
    private static final String MERGE_TASK_MODE_SINGLE = "single";

    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private GeoClient geoClient;
    @Autowired
    private AgencyScopeFeign agencyScopeFeign;
    @Autowired
    private IOrderClassifyService orderClassifyService;
    @Autowired
    private IOrderClassifyOrderService orderClassifyOrderService;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private CargoFeign cargoFeign;
    @Autowired
    private TaskOrderClassifyRecordService taskOrderClassifyRecordService;

    /**
     * 动态参数服务（PAY-008 / R1 dispatch 拉单支付闸门读取）。允许缺省：无库/单测场景按开关默认值 false 处理。
     */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    /**
     * 客户授信额度（PAY-004）：允许缺省——单测/未引入 oms-api 的场景不做额度过滤。
     */
    @Autowired(required = false)
    private CustomerCreditLimitFeign customerCreditLimitFeign;

    /**
     * 运单服务（ORD-05）：只用于读合单组的 {@code parent_id}/{@code merge_status}，
     * 把子单所在分组并入主单分组。允许缺省——work 未装配时按 fail-open 处理，保持原分组行为。
     */
    @Autowired(required = false)
    private TransportOrderFeign transportOrderFeign;

    /**
     * 操作日志统一写入组件（2026-12-26 并轨 SYS-06）：支付闸门拦截与放行留痕由本组件直接落
     * sys_operation_log，不再经 Feign → auth /internal/log 通道。允许缺省——无数据源场景/单测不阻断调度主流程。
     */
    @Autowired(required = false)
    private OperLogRecorder operLogRecorder;

    /**
     * 区划批量查询的兜底超时（秒，R-dispatch-0012）：仅用于防止 base 不可用时无限期挂住调度线程。
     */
    private static final long AREA_QUERY_TIMEOUT_SECONDS = 30L;

    /**
     * 百度地理编码（地址→经纬度）本地缓存：10 分钟 TTL。
     * key=标准化地址字符串；value= "lng,lat"。仅缓存成功结果（null 不缓存，失败可重试）。
     * 同一地址在缓存命中时不再发起外网 HTTP，显著降低事务持锁时间。
     */
    private final Cache<String, String> coordinateCache = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(5000)
            .build();

    /**
     * 百度反向地理编码（经纬度→区划信息 Map）本地缓存：10 分钟 TTL。
     * key=坐标字符串 "lng,lat"；value= 百度返回的 addressComponent Map。仅缓存成功结果。
     */
    private final Cache<String, Map> reverseGeoCache = CacheBuilder.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .maximumSize(5000)
            .build();

    /**
     * 订单分类核心逻辑
     * @param orgId 机构id（网点或者转运中心的id）
     * @param jobId 定时任务id
     * @param logId 日志id
     * @return
     */
    @Override
    public List<OrderClassifyGroupDTO> execute(Long orgId, Long jobId, Long logId) {
        // ============ 以下为「非事务」阶段：含 Feign / 百度地图等远程调用 ============
        // 1) 拉取本机构下的新订单与中转订单（远程调用，不持库事务）
        List<OrderDTO> newOrderList = orderFeign.list(buildOrderSearch(orgId, OrderStatus.OUTLETS_WAREHOUSE.getCode()));
        List<OrderDTO> transferOrderList = orderFeign.list(buildOrderSearch(orgId, OrderStatus.IN_TRANSIT.getCode()));
        // PAY-008（R1，独立灰度开关 pay.gate.dispatch-enabled 默认 false）：dispatch 按 status=4/6 拉单建运输任务，
        // 必须在拉单后立即剔除「预付且未付」订单，否则未付单会被直接建成运输任务，绕过 C1 的取件/签收闸门。
        // 与 C1 的 pay.gate.enabled 同步灰度但开关独立；本开关关闭时不做任何过滤，候选与改造前完全一致。
        if (isDispatchPayGateEnabled()) {
            newOrderList = excludeUnpaidPrepaid(newOrderList, "新订单");
            transferOrderList = excludeUnpaidPrepaid(transferOrderList, "中转订单");
        }
        // PAY-004「超授信进 HOLD」：独立开关 pay.gate.credit-enabled（默认 false）。
        // 只对签约月结客户生效，超额单不进调度候选——留痕而非静默丢弃，人工可凭审计还原。
        if (isCreditGateEnabled()) {
            CreditFilterResult newResult = excludeOverCredit(newOrderList, "新订单");
            CreditFilterResult transferResult = excludeOverCredit(transferOrderList, "中转订单");
            newOrderList = newResult.kept;
            transferOrderList = transferResult.kept;
            auditGate(newResult, transferResult);
        }
        log.info("查询到新订单个数：{}，中转订单个数：{}", newOrderList.size(), transferOrderList.size());

        // 2) 扫描本批所有订单涉及的省/市/区 id，批量查询一次区划（仅一次 areaFeign 调用）
        Set<Long> areaIds = new HashSet<>();
        collectAreaIds(newOrderList, areaIds);
        collectAreaIds(transferOrderList, areaIds);
        Map<Long, AreaDTO> areaMap = Collections.emptyMap();
        if (!areaIds.isEmpty()) {
            areaMap = getAreaMap(areaIds);
        }

        // 2.5) 批量拉取所有涉及区县的网点列表（agencyScopeMap，key=areaId）。
        // 逐单 getStartAgencyId/getEndAgencyId 先查此缓存，miss 再调 Feign 兜底，
        // 把"100 单 × N 次逐单 Feign"收敛成"unique areaId 数 × 1 次 Feign"。
        Map<String, List<AgencyScopeDto>> agencyScopeMap = buildAgencyScopeMap(newOrderList, transferOrderList);

        // 2.6) adcode -> AreaDTO 的本批缓存（R-dispatch-0011）：
        // getStartAgencyId/getEndAgencyId 里原有一句 areaFeign.getByCode(adcode + "000000")，
        // 逐单发一次 Feign；同一区县的多单会重复查。缓存只存「查得到」的正结果，
        // 查不到仍走原路径逐单调（行为不变），且生命周期限本批，避免实例级缓存跨租户串数据。
        Map<String, AreaDTO> areaByAdcodeCache = new HashMap<>();

        // 3) 分类（远程调用主要在拼地址/调地图，已通过 areaMap 批量 + 地图缓存去重）
        List<OrderClassifyDTO> orderClassifyDTOS = new ArrayList<>();
        orderClassifyDTOS.addAll(classifyNewOrders(newOrderList, orgId, areaMap, agencyScopeMap, areaByAdcodeCache));
        orderClassifyDTOS.addAll(classifyTransferOrders(transferOrderList, orgId, areaMap, agencyScopeMap, areaByAdcodeCache));

        // 进行订单分类
        Map<String, List<OrderClassifyDTO>> orderClassifyDTOGroup = orderClassifyDTOS.stream().collect(Collectors.groupingBy(OrderClassifyDTO::groupBy));
        // ORD-05（《82》§PRD-3.1「合单对调度生效」）：把子单分组并入主单分组，让合并组只产出 1 个运输任务。
        // 开关 waybill.merge.task.mode（默认 single）；work 不可用时 fail-open 退回原分组。
        orderClassifyDTOGroup = convergeMergeGroups(orderClassifyDTOGroup);

        // 进行对象转换，将当前Map对象转为 List<OrderClassifyGroupDTO>类型
        List<OrderClassifyGroupDTO> orderClassifyGroupDTOS = new ArrayList<>();
        orderClassifyDTOGroup.forEach((key,value) -> {
            OrderClassifyGroupDTO.OrderClassifyGroupDTOBuilder groupBuilder = OrderClassifyGroupDTO.builder();
            groupBuilder.key(key);
            // 获取原始订单ID列表
            List<String> orderIds = value.stream().map((item) -> item.getOrder().getId()).collect(Collectors.toList());
            groupBuilder.orders(orderIds);
            OrderClassifyGroupDTO orderClassifyGroupDTO = groupBuilder.build();
            orderClassifyGroupDTOS.add(orderClassifyGroupDTO);
        });

        // ============ 货量汇总（C8《77》§8.8-1）：批量查货物，补分组件数/重量/体积 ============
        // 一次性批量调用 CargoFeign.list，禁止逐单 N+1；货量缺失/非法的订单保留在分组内但标记不完整，
        // 由后续配载环节转人工，不影响其余订单调度。
        attachCargoMeasures(orderClassifyGroupDTOS);

        // ============ 以下为「事务」阶段：仅落库 ============
        // 将分类结果保存到数据库（独立 Bean 持有独立事务，避免远程调用占用数据库长事务）
        taskOrderClassifyRecordService.saveRecord(orderClassifyGroupDTOS, jobId, logId);

        return orderClassifyGroupDTOS;
    }

    /**
     * dispatch 拉单支付闸门是否开启（PAY-008 / R1，键 {@code pay.gate.dispatch-enabled}），口径统一由
     * {@link PayGate} 定义。读取 DynamicConfigService（sys_config → Environment，30s TTL 热生效）；
     * 服务缺失或读取异常时按关闭处理，保证灰度开关默认 false 时对现有调度零影响。
     */
    private boolean isDispatchPayGateEnabled() {
        return PayGate.isDispatchEnabled(dynamicConfigService);
    }

    /**
     * 从调度候选中剔除「预付且未付」的订单（PAY-008 / R1）。返回新列表，不修改入参。
     *
     * @param orders 候选订单（可为 null/空）
     * @param scene  日志场景（新订单 / 中转订单）
     */
    private List<OrderDTO> excludeUnpaidPrepaid(List<OrderDTO> orders, String scene) {
        if (CollectionUtils.isEmpty(orders)) {
            return new ArrayList<>();
        }
        List<OrderDTO> kept = new ArrayList<>(orders.size());
        List<String> blockedIds = new ArrayList<>();
        for (OrderDTO order : orders) {
            if (order == null) {
                continue;
            }
            if (PayGate.isUnpaidPrepaid(order.getPaymentMethod(), order.getPaymentStatus())) {
                blockedIds.add(order.getId());
            } else {
                kept.add(order);
            }
        }
        if (!blockedIds.isEmpty()) {
            log.info("[PAY-008] dispatch 支付闸门开启，{}拦截预付未付订单 {} 单，放行 {} 单",
                    scene, blockedIds.size(), kept.size());
            if (log.isDebugEnabled()) {
                log.debug("[PAY-008] {}被拦截订单: {}", scene, blockedIds);
            }
        }
        return kept;
    }

    /**
     * 超授信拦截是否开启（PAY-004，键 {@code pay.gate.credit-enabled}），口径统一由 {@link PayGate} 定义。
     */
    private boolean isCreditGateEnabled() {
        return PayGate.isCreditEnabled(dynamicConfigService);
    }

    /**
     * 从调度候选中剔除「月结且加上本单后超授信」的订单（PAY-004）。返回新列表，不修改入参。
     *
     * <p>只对签约月结（付款方式 2 等非预付值）客户生效；散客预付归 {@link #excludeUnpaidPrepaid} 管。
     * 未配置额度的客户视为不限额，直接放行（不因额度服务缺配置而拦单）。</p>
     *
     * <p>fail-open：额度 Feign 不可用/降级/异常时按「无额度数据」全量放行并告警——
     * 额度校验是风险提示，不应让 oms 抖动把整批月结单卡死在闸门外。</p>
     */
    private CreditFilterResult excludeOverCredit(List<OrderDTO> orders, String scene) {
        CreditFilterResult result = new CreditFilterResult();
        result.scene = scene;
        if (CollectionUtils.isEmpty(orders)) {
            result.kept = new ArrayList<>();
            return result;
        }
        List<String> monthlyClientIds = new ArrayList<>();
        for (OrderDTO order : orders) {
            if (order != null && isMonthlySettlement(order)) {
                monthlyClientIds.add(order.getMemberId());
            }
        }
        Map<String, CreditSummary> summaries = loadCreditSummaries(monthlyClientIds);

        List<OrderDTO> kept = new ArrayList<>(orders.size());
        for (OrderDTO order : orders) {
            if (order == null) {
                continue;
            }
            if (!isMonthlySettlement(order)) {
                kept.add(order);
                result.releasedNonMonthly++;
                continue;
            }
            CreditSummary summary = summaries.get(order.getMemberId());
            BigDecimal credit = summary == null ? null : summary.creditAmount;
            if (credit == null) {
                // 拿不到汇总（额度服务不可用/降级返回空 Map）：fail-open 放行，不阻断调度
                kept.add(order);
                result.releasedNoLimit++;
                continue;
            }
            BigDecimal used = summary.usedAmount == null ? BigDecimal.ZERO : summary.usedAmount;
            BigDecimal amount = order.getAmount() == null ? BigDecimal.ZERO : order.getAmount();
            if (used.add(amount).compareTo(credit) > 0) {
                result.blockedCount++;
                result.blockedDetail.append(order.getId())
                        .append("(客户").append(order.getMemberId())
                        .append(" 已用").append(used.stripTrailingZeros().toPlainString())
                        .append("+本单").append(amount.stripTrailingZeros().toPlainString())
                        .append(">额度").append(credit.stripTrailingZeros().toPlainString()).append(") ");
                log.info("[PAY-004] dispatch 超授信拦截 {}：订单{} 客户{} 已用{} + 本单{} > 额度{}",
                        scene, order.getId(), order.getMemberId(), used, amount, credit);
            } else {
                kept.add(order);
                result.releasedWithinLimit++;
            }
        }
        result.kept = kept;
        return result;
    }

    /** 签约月结判定：付款方式非空且非 1（预结/预付）即视作月结，与 D1=C 无 COD 口径一致 */
    private boolean isMonthlySettlement(OrderDTO order) {
        Integer method = order.getPaymentMethod();
        return method != null && method != PAYMENT_METHOD_PREPAID;
    }

    /**
     * 批量取额度汇总（一次 Feign，禁止逐单调用）。
     * key=clientId；不可用时返回空 Map（调用方按未配置额度放行）。
     */
    private Map<String, CreditSummary> loadCreditSummaries(Collection<String> clientIds) {
        Map<String, CreditSummary> empty = new HashMap<>();
        if (customerCreditLimitFeign == null || CollectionUtils.isEmpty(clientIds)) {
            return empty;
        }
        List<String> ids = clientIds.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            return empty;
        }
        try {
            Result response = customerCreditLimitFeign.summarize(String.join(",", ids));
            if (response == null || !Integer.valueOf(0).equals(response.get("code"))
                    || !(response.get("data") instanceof List<?> list)) {
                log.warn("[PAY-004] 额度汇总返回异常，本批按未配置额度放行: {}", response == null ? "null" : response.get("msg"));
                return empty;
            }
            Map<String, CreditSummary> map = new HashMap<>();
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> row)) {
                    continue;
                }
                Object clientId = row.get("clientId");
                if (clientId == null) {
                    continue;
                }
                map.put(String.valueOf(clientId), new CreditSummary(toAmount(row.get("creditAmount")),
                        toAmount(row.get("usedAmount"))));
            }
            return map;
        } catch (Exception e) {
            log.warn("[PAY-004] 额度汇总调用失败，本批按未配置额度放行: {}", e.getMessage());
            return empty;
        }
    }

    private BigDecimal toAmount(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 闸门审计留痕（SYS-06，经公共组件 {@link OperLogRecorder} 直落 sys_operation_log）：
     * 拦截逐单一条（可凭订单号还原判定依据），放行当批每条通道一条汇总（避免逐单刷库）。
     */
    private void auditGate(CreditFilterResult newOrders, CreditFilterResult transferOrders) {
        for (CreditFilterResult result : List.of(newOrders, transferOrders)) {
            if (result.blockedDetail.length() > 0) {
                audit("支付闸门拦截", "dispatch·超授信拦截",
                        truncate(result.scene + " 拦截 " + result.blockedCount + " 单：" + result.blockedDetail, 2000));
            }
            if (result.releasedNonMonthly + result.releasedNoLimit + result.releasedWithinLimit > 0) {
                audit("支付闸门放行", "dispatch·超授信放行",
                        truncate(result.scene + " 放行 "
                                + (result.releasedNonMonthly + result.releasedNoLimit + result.releasedWithinLimit)
                                + " 单（额度内 " + result.releasedWithinLimit
                                + " / 未配置额度 " + result.releasedNoLimit
                                + " / 非月结 " + result.releasedNonMonthly + "）", 2000));
            }
        }
    }

    private void audit(String actionType, String title, String detail) {
        if (operLogRecorder == null) {
            return;
        }
        try {
            // 并轨公共组件：与 Web 拦截器同一套 newRow/save（脱敏 + 静默），仅写入通道不再经 Feign→auth
            SysOperationLog row = operLogRecorder.newRow("dispatch", actionType);
            row.setTitle(title);
            row.setRequestUri("/dispatch/task-order-classify");
            row.setRequestMethod("SCHEDULE");
            row.setStatus(1);
            row.setErrorMsg(detail);
            operLogRecorder.save(row);
        } catch (Exception e) {
            log.warn("[支付闸门] 审计落库失败（不影响业务）: {}", e.getMessage());
        }
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }

    /** 单条通道（新订单/中转订单）的超授信过滤结果 */
    private static final class CreditFilterResult {
        private String scene = "";
        private List<OrderDTO> kept = new ArrayList<>();
        private int blockedCount;
        private int releasedWithinLimit;
        private int releasedNoLimit;
        private int releasedNonMonthly;
        private final StringBuilder blockedDetail = new StringBuilder();
    }

    /** 额度汇总视图（creditAmount 为 null 表示未配置额度） */
    private record CreditSummary(BigDecimal creditAmount, BigDecimal usedAmount) {
    }

    /**
     * 构造按机构/状态查询订单的搜索条件
     */
    private OrderSearchDTO buildOrderSearch(Long orgId, Integer status) {
        OrderSearchDTO orderSearchDTO = new OrderSearchDTO();
        orderSearchDTO.setStatus(status);
        // itxinfei-logistics-oms 边界：currentAgencyId 为 String
        orderSearchDTO.setCurrentAgencyId(IdConvert.toStr(orgId));
        return orderSearchDTO;
    }

    /**
     * ORD-05 合单组收敛（《82》§PRD-3.1、§PRD-7 决策 2 选 A）：
     * 把子单（{@code merge_status=split_child}）所在分组并入主单（{@code merged}）所在分组，
     * 使同一合并组只产出 <b>1 个运输任务</b>，而不是主/子单各建一个。
     *
     * <p>为什么是「并桶」而不是「丢掉子单」：子单货量必须随车走，直接过滤会让配载重量/体积凭空少一块；
     * 并桶后子单仍在候选里，与主单同组同车，满足 §PRD-3.1「任务挂全部子单」。</p>
     *
     * <p>只在 {@code waybill.merge.task.mode=single}（默认）时生效；取 perWaybill 即退回改造前
     * 「一单一任务」行为。读运单信息只发一次批量 {@code findByOrderIds}，不逐单调。</p>
     *
     * <p>fail-open：work 未装配 / 远程不可用（fallback 返回空）/ 读取异常时原样返回分组——
     * 合单只是「少建一个任务」的优化，不允许让整轮调度失败。</p>
     */
    private Map<String, List<OrderClassifyDTO>> convergeMergeGroups(Map<String, List<OrderClassifyDTO>> grouped) {
        if (!isMergeSingleTaskMode() || grouped == null || grouped.size() < 2) {
            return grouped;
        }
        Set<Long> orderIds = new LinkedHashSet<>();
        for (List<OrderClassifyDTO> group : grouped.values()) {
            for (OrderClassifyDTO dto : group) {
                Long orderId = parseOrderId(dto);
                if (orderId != null) {
                    orderIds.add(orderId);
                }
            }
        }
        if (orderIds.isEmpty()) {
            return grouped;
        }
        List<TransportOrderDTO> transportOrders = safeFindTransportOrders(new ArrayList<>(orderIds));
        if (CollectionUtils.isEmpty(transportOrders)) {
            log.info("[ORD-05] 本批 {} 个订单无运单数据（work 不可用或尚未建单），跳过分组合并", orderIds.size());
            return grouped;
        }
        MergeGroupConverger.Outcome outcome = MergeGroupConverger.converge(grouped, transportOrders);
        if (outcome.mergedCount() > 0) {
            log.info("[ORD-05] 合单组收敛完成：{} 个分组并入主单分组，本轮分组数 {} -> {}",
                    outcome.mergedCount(), grouped.size(), outcome.groups().size());
            if (log.isDebugEnabled()) {
                log.debug("[ORD-05] 收敛后分组 key={}", outcome.groups().keySet());
            }
        }
        return outcome.groups();
    }

    /** 合单任务模式是否为 single（默认）。服务缺失/读异常一律按 single，即维持 PRD 默认口径 */
    private boolean isMergeSingleTaskMode() {
        if (dynamicConfigService == null) {
            return true;
        }
        try {
            String mode = dynamicConfigService.get(CONFIG_WAYBILL_MERGE_TASK_MODE, MERGE_TASK_MODE_SINGLE);
            return MERGE_TASK_MODE_SINGLE.equalsIgnoreCase(StringUtils.trimToEmpty(mode));
        } catch (Exception e) {
            return true;
        }
    }

    /** 批量查运单（ORD-05 专用）。任何异常都按空处理并告警，绝不阻断调度 */
    private List<TransportOrderDTO> safeFindTransportOrders(List<Long> orderIds) {
        if (transportOrderFeign == null || CollectionUtils.isEmpty(orderIds)) {
            return Collections.emptyList();
        }
        try {
            List<TransportOrderDTO> list = transportOrderFeign.findByOrderIds(orderIds);
            return list == null ? Collections.emptyList() : list;
        } catch (Exception e) {
            log.warn("[ORD-05] 批量查询运单失败，本批按原分组调度（fail-open）: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /** 订单ID（oms String 边界）转 Long；非法返回 null（该单不参与合单收敛） */
    private Long parseOrderId(OrderClassifyDTO dto) {
        if (dto == null || dto.getOrder() == null || StringUtils.isBlank(dto.getOrder().getId())) {
            return null;
        }
        try {
            return Long.valueOf(dto.getOrder().getId().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 批量汇总分组货量（C8《77》§8.8-1）
     *
     * <p>一次 {@code CargoFeign.list(orderIds)} 拉取本批全部订单货物，按订单聚合件数/重量/体积，
     * 写入分组的 plannedQuantity/plannedWeight/plannedVolume 与引擎输入 cargoItems。</p>
     *
     * <p>口径：优先取货物的 totalWeight/totalVolume，为空时回退 weight/volume；同一订单多条货物累加。
     * 货量缺失或数值非法（件数/重量/体积任一非正）的订单由配载引擎记为缺货量异常并转人工。</p>
     *
     * @param groups 待补货量的分类分组
     */
    private void attachCargoMeasures(List<OrderClassifyGroupDTO> groups) {
        if (CollectionUtils.isEmpty(groups)) {
            return;
        }
        Set<String> orderIdSet = new LinkedHashSet<>();
        for (OrderClassifyGroupDTO group : groups) {
            if (group.getOrders() == null) {
                continue;
            }
            for (String orderId : group.getOrders()) {
                if (StringUtils.isNotBlank(orderId)) {
                    orderIdSet.add(orderId.trim());
                }
            }
        }
        if (orderIdSet.isEmpty()) {
            return;
        }

        List<OrderCargoDto> cargos = null;
        try {
            cargos = cargoFeign.list(new ArrayList<>(orderIdSet));
        } catch (Exception e) {
            // Feign 降级/远程不可用：不阻断调度，货量统一视为缺失转人工
            log.warn("[C8] 批量查询订单货量失败，本批订单转人工配载: {}", e.getMessage());
        }
        Map<String, CargoAggregate> aggregateMap = new HashMap<>();
        if (cargos != null) {
            for (OrderCargoDto cargo : cargos) {
                if (cargo == null || StringUtils.isBlank(cargo.getOrderId())) {
                    continue;
                }
                CargoAggregate agg = aggregateMap.computeIfAbsent(cargo.getOrderId().trim(),
                        k -> new CargoAggregate());
                agg.add(cargo);
            }
        }

        for (OrderClassifyGroupDTO group : groups) {
            if (group.getOrders() == null || group.getOrders().isEmpty()) {
                continue;
            }
            int qty = 0;
            BigDecimal weight = BigDecimal.ZERO;
            BigDecimal volume = BigDecimal.ZERO;
            boolean ready = true;
            List<LoadCargoItem> items = new ArrayList<>();
            for (String orderId : group.getOrders()) {
                if (StringUtils.isBlank(orderId)) {
                    ready = false;
                    continue;
                }
                String key = orderId.trim();
                CargoAggregate agg = aggregateMap.get(key);
                int itemQty = agg == null ? 0 : agg.quantity;
                BigDecimal itemWeight = agg == null ? BigDecimal.ZERO : agg.weight;
                BigDecimal itemVolume = agg == null ? BigDecimal.ZERO : agg.volume;
                boolean itemReady = itemQty > 0 && itemWeight.signum() > 0 && itemVolume.signum() > 0;
                if (!itemReady) {
                    ready = false;
                }
                qty += itemQty;
                weight = weight.add(itemWeight);
                volume = volume.add(itemVolume);
                items.add(LoadCargoItem.builder()
                        .orderId(key)
                        .startOrgId(group.getStartOrgId())
                        .endOrgId(group.getEndOrgId())
                        .currentOrgId(group.getCurrentOrgId())
                        .quantity(itemQty)
                        .weight(itemWeight)
                        .volume(itemVolume)
                        // P2-⑤ 传递完整 goodsTypeIds 集合，后续 enrich 批量查 categoryCode 并取最严格者
                        .goodsTypeIds(agg == null || agg.goodsTypeIds.isEmpty() ? null : agg.goodsTypeIds)
                        .build());
            }
            group.setPlannedQuantity(qty);
            group.setPlannedWeight(weight);
            group.setPlannedVolume(volume);
            group.setCargoItems(items);
            if (!ready) {
                log.warn("[C8] 分组[key={}]存在货量缺失/非法订单，不参与自动配载，订单数={}",
                        group.getKey(), group.getOrders().size());
            }
        }
    }

    /**
     * 单订单货量聚合累加器（申报口径）
     */
    private static final class CargoAggregate {
        private int quantity;
        private BigDecimal weight = BigDecimal.ZERO;
        private BigDecimal volume = BigDecimal.ZERO;
        /** 该订单涉及的所有货物类型 ID（P2-⑤ 用于 categoryCode enrich） */
        private Set<String> goodsTypeIds = new HashSet<>();

        private void add(OrderCargoDto cargo) {
            this.quantity += cargo.getQuantity() == null ? 0 : cargo.getQuantity();
            BigDecimal w = cargo.getTotalWeight() != null && cargo.getTotalWeight().signum() > 0
                    ? cargo.getTotalWeight() : cargo.getWeight();
            BigDecimal v = cargo.getTotalVolume() != null && cargo.getTotalVolume().signum() > 0
                    ? cargo.getTotalVolume() : cargo.getVolume();
            if (w != null) {
                this.weight = this.weight.add(w);
            }
            if (v != null) {
                this.volume = this.volume.add(v);
            }
            if (StringUtils.isNotBlank(cargo.getGoodsTypeId())) {
                this.goodsTypeIds.add(cargo.getGoodsTypeId().trim());
            }
        }
    }

    /**
     * 按 adcode 查区域，命中本批缓存则不发起 Feign（R-dispatch-0011）。
     *
     * <p>只缓存「查得到」的结果：查不到仍返回 null 并逐单重试，保持原有异常语义与失败可观测性；
     * 缓存由 {@code execute()} 每批新建，方法结束即释放，不做实例级长生命周期缓存。</p>
     */
    private AreaDTO getByCodeCached(String adcode, Map<String, AreaDTO> cache) {
        if (cache == null) {
            return areaFeign.getByCode(adcode + "000000");
        }
        AreaDTO hit = cache.get(adcode);
        if (hit != null) {
            return hit;
        }
        AreaDTO area = areaFeign.getByCode(adcode + "000000");
        if (area != null) {
            cache.put(adcode, area);
        }
        return area;
    }

    /**
     * 一次性批量查询本批涉及的区划信息（替代原 buildFullAddress 内逐单 .get() 阻塞远程查）。
     */
    private Map<Long, AreaDTO> getAreaMap(Set<Long> areaIds) {
        try {
            CompletableFuture<Map<Long, AreaDTO>> future = XfCompletableFuture.areaMapFuture(areaFeign, null, areaIds);
            // R-dispatch-0012：原来裸 get() 没有超时，base 服务挂了会一直挂着调度线程；
            // 30s 只是兜底上限（正常批量区划查询是毫秒级），超时按失败处理并中断任务，语义与既有失败路径一致。
            Map<Long, AreaDTO> map = future.get(AREA_QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return map == null ? Collections.emptyMap() : map;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw exceptionHappend("地址区划查询被中断");
        } catch (TimeoutException e) {
            log.error("[地址区划] 批量查询超时（{}s）: areaIds={}", AREA_QUERY_TIMEOUT_SECONDS, areaIds);
            throw exceptionHappend("地址区划查询超时");
        } catch (Exception e) {
            throw exceptionHappend("地址区划查询失败: " + e.getMessage());
        }
    }

    /**
     * 收集订单列表中发件/收件省、市、区 id（无效的静默跳过，不抛业务异常）。
     */
    private void collectAreaIds(List<OrderDTO> orders, Set<Long> areaIds) {
        if (CollectionUtils.isEmpty(orders)) {
            return;
        }
        for (OrderDTO order : orders) {
            addAreaId(areaIds, order.getSenderProvinceId());
            addAreaId(areaIds, order.getSenderCityId());
            addAreaId(areaIds, order.getSenderCountyId());
            addAreaId(areaIds, order.getReceiverProvinceId());
            addAreaId(areaIds, order.getReceiverCityId());
            addAreaId(areaIds, order.getReceiverCountyId());
        }
    }

    private void addAreaId(Set<Long> areaIds, String rawId) {
        Long id = tryParseAreaId(rawId);
        if (id != null) {
            areaIds.add(id);
        }
    }

    /**
     * 区划id 字符串转 Long：空白/非数字返回 null（收集阶段静默跳过，不抛异常）。
     */
    private Long tryParseAreaId(String rawId) {
        if (StringUtils.isBlank(rawId)) {
            return null;
        }
        try {
            return Long.valueOf(rawId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 批量拉取网点列表：扫描本批所有订单涉及的区县，对每个 unique countyId 调一次 Feign，
     * 把原来逐单 getStartAgencyId/getEndAgencyId 的 N 次远程调用收敛成 unique countyId 数次。
     *
     * @return key = 区县 areaId（String），value = 该区县下所有网点围栏
     */
    private Map<String, List<AgencyScopeDto>> buildAgencyScopeMap(List<OrderDTO> newOrders,
                                                                  List<OrderDTO> transferOrders) {
        Map<String, List<AgencyScopeDto>> result = new HashMap<>();
        Set<String> countyIds = new LinkedHashSet<>();
        collectCountyIds(newOrders, countyIds);
        collectCountyIds(transferOrders, countyIds);
        for (String countyId : countyIds) {
            try {
                List<AgencyScopeDto> scopes = agencyScopeFeign.findAllAgencyScope(countyId, null, null, null);
                if (scopes != null && !scopes.isEmpty()) {
                    result.put(countyId, scopes);
                }
            } catch (Exception e) {
                log.warn("[buildAgencyScopeMap] 区县[{}]网点列表拉取失败，逐单 fallback Feign 兜底: {}",
                        countyId, e.getMessage());
            }
        }
        log.info("[buildAgencyScopeMap] 批量拉取网点列表完成: unique countyId={}, 命中缓存={}",
                countyIds.size(), result.size());
        return result;
    }

    private void collectCountyIds(List<OrderDTO> orders, Set<String> countyIds) {
        if (CollectionUtils.isEmpty(orders)) {
            return;
        }
        for (OrderDTO o : orders) {
            if (StringUtils.isNotBlank(o.getSenderCountyId())) countyIds.add(o.getSenderCountyId());
            if (StringUtils.isNotBlank(o.getReceiverCountyId())) countyIds.add(o.getReceiverCountyId());
        }
    }

    /**
     * 根据订单列表分类「新订单」（当前入库网点为起点）。
     * @param orderList 已拉取的订单列表（远程调用已在外层完成）
     * @param orgId     当前机构id
     * @param areaMap   本批批量查询出的区划映射
     */
    private List<OrderClassifyDTO> classifyNewOrders(List<OrderDTO> orderList, Long orgId,
                                                     Map<Long, AreaDTO> areaMap,
                                                     Map<String, List<AgencyScopeDto>> agencyScopeMap,
                                                     Map<String, AreaDTO> areaByAdcodeCache) {
        if (CollectionUtils.isEmpty(orderList)) {
            return new ArrayList<>();
        }
        // 【P0事务隔离】同下：单订单分类失败仅跳过该订单，不中断整轮调度。
        List<OrderClassifyDTO> orderClassifyDTOList = orderList.stream().map((item) -> {
            try {
                OrderClassifyDTO.OrderClassifyDTOBuilder orderBuilder = OrderClassifyDTO.builder();
                orderBuilder.order(item);//原始订单
                orderBuilder.startOrgId(orgId);//起始机构（当前入库网点）
                orderBuilder.endOrgId(IdConvert.toLong(getEndAgencyId(item, areaMap, agencyScopeMap, areaByAdcodeCache)));//目的地机构（目的地网点）
                orderBuilder.orderType(item.getOrderType());
                orderBuilder.currentOrgId(orgId);
                return orderBuilder.build();
            } catch (Exception e) {
                log.error("[classifyNewOrders] 订单[{}]分类失败，跳过该订单（不影响本机构其余订单调度）: {}",
                        item != null ? item.getId() : "null", e.getMessage());
                return null;
            }
        }).filter(Objects::nonNull).collect(Collectors.toList());

        return orderClassifyDTOList;
    }

    /**
     * 根据订单列表分类「中转订单」（运输中）。
     * @param orderList 已拉取的订单列表（远程调用已在外层完成）
     * @param orgId     当前机构id
     * @param areaMap   本批批量查询出的区划映射
     */
    private List<OrderClassifyDTO> classifyTransferOrders(List<OrderDTO> orderList, Long orgId,
                                                          Map<Long, AreaDTO> areaMap,
                                                          Map<String, List<AgencyScopeDto>> agencyScopeMap,
                                                          Map<String, AreaDTO> areaByAdcodeCache) {
        if (CollectionUtils.isEmpty(orderList)) {
            return new ArrayList<>();
        }
        // 【P0事务隔离】单订单分类失败（地址异常/区域不一致/网点缺失/地图异常等）不应中断
        // 整个机构的调度轮次：此处对每条订单单独 try-catch，失败订单仅记录日志并跳过（filter 掉），
        // 其余订单继续参与分类与调度，避免"一单出错、整轮回滚、全部漏调度"。
        List<OrderClassifyDTO> orderClassifyDTOList = orderList.stream().map((item) -> {
            try {
                OrderClassifyDTO.OrderClassifyDTOBuilder orderBuilder = OrderClassifyDTO.builder();
                orderBuilder.order(item);//原始订单
                orderBuilder.startOrgId(IdConvert.toLong(getStartAgencyId(item, areaMap, agencyScopeMap, areaByAdcodeCache)));//起始机构
                orderBuilder.endOrgId(IdConvert.toLong(getEndAgencyId(item, areaMap, agencyScopeMap, areaByAdcodeCache)));//目的地机构（目的地网点）
                orderBuilder.orderType(item.getOrderType());
                orderBuilder.currentOrgId(orgId);
                return orderBuilder.build();
            } catch (Exception e) {
                log.error("[classifyTransferOrders] 订单[{}]分类失败，跳过该订单（不影响本机构其余订单调度）: {}",
                        item != null ? item.getId() : "null", e.getMessage());
                return null;
            }
        }).filter(Objects::nonNull).collect(Collectors.toList());

        return orderClassifyDTOList;
    }

    /**
     * 根据订单获得起始机构id
     * @param order   订单
     * @param areaMap 本批批量区划映射
     * @return
     */
    private String getStartAgencyId(OrderDTO order, Map<Long, AreaDTO> areaMap,
                                    Map<String, List<AgencyScopeDto>> agencyScopeMap,
                                    Map<String, AreaDTO> areaByAdcodeCache) {
        // 根据当前订单获取发件人地址详细信息，包含省市区
        String address = senderFullAddress(order, areaMap);
        if(StringUtils.isBlank(address)){
            throw exceptionHappend("发件人地址不能为空");
        }

        // 调用百度地图工具类，根据地址获取对应的经纬度坐标（走本地缓存，命中则不发外网）
        String location = getCoordinateCached(address);
        if(StringUtils.isBlank(location)){
            // 百度地图不可用（未配置AK/外网不通）：按发件区县确定性匹配覆盖网点，
            // 不依赖外网、结果可重复，保证内网调度链路不被地图服务中断
            String fallbackAgencyId = resolveAgencyByCountyId(order.getSenderCountyId(), agencyScopeMap);
            if(StringUtils.isNotBlank(fallbackAgencyId)){
                log.info("百度地图不可用，按发件区县[{}]确定性匹配起始网点[{}]", order.getSenderCountyId(), fallbackAgencyId);
                return fallbackAgencyId;
            }
            throw exceptionHappend("发件人地址不正确");
        }

        log.info("地址解析完成，坐标={}", location);

        // 根据经纬度坐标获取对应的区县检查通过百度地图获取的区域是否和下单时选择的区域一致
        Map map = getLocationByPositionCached(location);// 根据经纬度获取对应的区域信息（从百度官方获取，走缓存）
        if(ObjectUtils.isEmpty(map)){
            throw exceptionHappend("根据经纬度获取区域信息为空");
        }

        String adcode = (String) map.get("adcode");

        // 根据adcode（区域编码）查询我们系统中的区域信息
        AreaDTO area = getByCodeCached(adcode, areaByAdcodeCache);
        if(area == null){
            throw exceptionHappend("没有查询到区域数据");
        }

        // order 侧的区域 id 是 String（列 varchar(20)），area.getId() 是 Long，
        // 直接 equals 恒 false，会让每一单都被判成"区域不一致"而无法进分单
        if (!Strings.CS.equals(order.getSenderCountyId(), String.valueOf(area.getId()))) {
            throw exceptionHappend("发件地址区域id和根据坐标计算出的区域不一致");
        }

        // 查询当前区县下的所有网点：先查本批预拉缓存，miss 再逐单 Feign 兜底
        String areaIdKey = area.getId().toString();
        List<AgencyScopeDto> agencyScope = agencyScopeMap != null ? agencyScopeMap.get(areaIdKey) : null;
        if (agencyScope == null) {
            agencyScope = agencyScopeFeign.findAllAgencyScope(areaIdKey, null, null, null);
        }
        if(agencyScope == null || agencyScope.isEmpty()){
            throw exceptionHappend("无法获取收件人所在网点信息");
        }

        // 计算当前区域下所有网点距离收件人地址最近的网点
        Result result = caculate(agencyScope,location);

        return (String) result.get("agencyId");
    }

    /**
     * 获得发件人详细地址信息
     * @param order   订单
     * @param areaMap 本批批量区划映射
     * @return
     */
    private String senderFullAddress(OrderDTO order, Map<Long, AreaDTO> areaMap) {
        return buildFullAddress(areaMap, "发件人", order.getSenderProvinceId(), order.getSenderCityId(),
                order.getSenderCountyId(), order.getSenderAddress());
    }

    /**
     * 拼装「省+市+区+详细地址」全地址（发件/收件共用）。
     *
     * <p>健壮性约束（区划数据缺失必须给出业务原因，不能抛 NPE）：区划数据来自调用方批量透传的
     * {@code areaMap}（已在 execute 入口一次性查询），不再在方法内逐单发起 {@code areaFeign} 远程阻塞调用。</p>
     *
     * @param areaMap  本批批量区划映射（id -> AreaDTO）
     * @param roleLabel 角色标签（发件人/收件人），用于异常文案
     * @param provinceId 省id
     * @param cityId     市id
     * @param countyId   区县id
     * @param detail     详细地址
     * @return 拼接后的完整地址
     */
    private String buildFullAddress(Map<Long, AreaDTO> areaMap, String roleLabel, String provinceId, String cityId,
                                    String countyId, String detail) {
        Long province = parseAreaId(provinceId, roleLabel + "省");
        Long city = parseAreaId(cityId, roleLabel + "市");
        Long county = parseAreaId(countyId, roleLabel + "区");

        if (areaMap == null || areaMap.isEmpty()) {
            throw exceptionHappend(roleLabel + "地址区划数据缺失（区划服务无返回）");
        }

        StringBuffer stringBuffer = new StringBuffer();
        stringBuffer.append(requireAreaName(areaMap, province, roleLabel + "省"))
                .append(requireAreaName(areaMap, city, roleLabel + "市"))
                .append(requireAreaName(areaMap, county, roleLabel + "区"))
                .append(StringUtils.isBlank(detail) ? "" : detail.trim());

        return stringBuffer.toString();
    }

    /**
     * 区划id 字符串转 Long：空白/非数字一律转成明确业务异常（避免 Long.valueOf 抛 NumberFormatException）
     */
    private Long parseAreaId(String rawId, String label) {
        if (StringUtils.isBlank(rawId)) {
            throw exceptionHappend(label + "区划id为空");
        }
        try {
            return Long.valueOf(rawId.trim());
        } catch (NumberFormatException e) {
            throw exceptionHappend(label + "区划id非法: " + rawId);
        }
    }

    /**
     * 取区划名称，缺失时给出带层级与id 的业务异常（替代原 NPE）
     */
    private String requireAreaName(Map<Long, AreaDTO> areaMap, Long areaId, String label) {
        AreaDTO area = areaMap.get(areaId);
        if (area == null || StringUtils.isBlank(area.getName())) {
            throw exceptionHappend(label + "区划数据缺失: id=" + areaId);
        }
        return area.getName();
    }

    /**
     * 获取目的地网点id
     * @param order   订单
     * @param areaMap 本批批量区划映射
     * @return
     */
    private String getEndAgencyId(OrderDTO order, Map<Long, AreaDTO> areaMap,
                                  Map<String, List<AgencyScopeDto>> agencyScopeMap,
                                  Map<String, AreaDTO> areaByAdcodeCache) {
        // 根据当前订单获取收件人地址详细信息，包含省市区，例如：北京市昌平区建材城西路金燕龙办公楼
        String address = receiverFullAddress(order, areaMap);
        if(StringUtils.isBlank(address)){
            throw exceptionHappend("收件人地址不能为空");
        }

        // 调用百度地图工具类，根据地址获取对应的经纬度坐标（走本地缓存，命中则不发外网）
        String location = getCoordinateCached(address);
        if(StringUtils.isBlank(location)){
            // 百度地图不可用（未配置AK/外网不通）：按收件区县确定性匹配覆盖网点，
            // 不依赖外网、结果可重复，保证内网调度链路不被地图服务中断
            String fallbackAgencyId = resolveAgencyByCountyId(order.getReceiverCountyId(), agencyScopeMap);
            if(StringUtils.isNotBlank(fallbackAgencyId)){
                log.info("百度地图不可用，按收件区县[{}]确定性匹配目的网点[{}]", order.getReceiverCountyId(), fallbackAgencyId);
                return fallbackAgencyId;
            }
            throw exceptionHappend("收件人地址不正确");
        }

        log.info("地址解析完成，坐标={}", location);

        // 根据经纬度获取对应的区县检查通过百度地图获取的区域是否和下单时选择的区域一致
        Map map = getLocationByPositionCached(location);// 根据经纬度获取对应的区域信息（从百度官方获取，走缓存）
        if(ObjectUtils.isEmpty(map)){
            throw exceptionHappend("根据经纬度获取区域信息为空");
        }

        String adcode = (String) map.get("adcode");

        // 根据adcode（区域编码）查询我们系统中的区域信息
        AreaDTO area = getByCodeCached(adcode, areaByAdcodeCache);
        if(area == null){
            throw exceptionHappend("没有查询到区域数据");
        }

        // 同上：Area.id 是 Long、order 侧县 id 是 varchar，直接 equals 恒 false
        if(!Strings.CS.equals(order.getReceiverCountyId(), String.valueOf(area.getId()))){
            throw exceptionHappend("收货地址区域id和根据坐标计算出的区域不一致");
        }

        // 查询当前区县下的所有网点：先查本批预拉缓存，miss 再逐单 Feign 兜底
        String areaIdKey = area.getId().toString();
        List<AgencyScopeDto> agencyScope = agencyScopeMap != null ? agencyScopeMap.get(areaIdKey) : null;
        if (agencyScope == null) {
            agencyScope = agencyScopeFeign.findAllAgencyScope(areaIdKey, null, null, null);
        }
        if(agencyScope == null || agencyScope.isEmpty()){
            throw exceptionHappend("无法获取收件人所在网点信息");
        }

        // 计算当前区域下所有网点距离收件人地址最近的网点
        Result result = caculate(agencyScope,location);

        return (String) result.get("agencyId");
    }

    /**
     * 从给定网点中查找覆盖指定点的网点
     * @param agencyScopes
     * @param location
     * @return
     */
    private Result caculate(List<AgencyScopeDto> agencyScopes,String location) {
        try {
            for (AgencyScopeDto agencyScopeDto : agencyScopes) {
                List<List<Map>> mutiPoints = agencyScopeDto.getMutiPoints();
                for (List<Map> list : mutiPoints) {
                    String[] originArray = location.split(",");
                    // 判断某个点是否在指定区域范围内
                    boolean flag = EntCoordSyncJob.isInScope(list, Double.parseDouble(originArray[0]), Double.parseDouble(originArray[1]));
                    if (flag) {
                        return Result.ok().put("agencyId", agencyScopeDto.getAgencyId());
                    }
                }
            }
            return Result.error(5000, "获取网点失败");
        } catch (Exception e) {
            log.error("获取网点失败", e);
            return Result.error(5000, "获取网点失败");
        }
    }

    /**
     * 抛出业务异常，中断当前流程
     * @param msg 错误信息
     */
    private RuntimeException exceptionHappend(String msg){
        return new RuntimeException(msg);
    }

    /**
     * 确定性兜底：按区县id查询覆盖该区域的网点（不依赖百度地图）。
     * 取该区县下配置的第一个网点，供百度地图不可用时使用。
     * @param countyId 区县id
     * @return 网点id，无配置时返回 null
     */
    private String resolveAgencyByCountyId(String countyId,
                                           Map<String, List<AgencyScopeDto>> agencyScopeMap) {
        if(StringUtils.isBlank(countyId)){
            return null;
        }
        // 先查本批预拉缓存，miss 再调 Feign 兜底
        List<AgencyScopeDto> agencyScopes = agencyScopeMap != null ? agencyScopeMap.get(countyId) : null;
        if (agencyScopes == null) {
            agencyScopes = agencyScopeFeign.findAllAgencyScope(countyId, null, null, null);
        }
        if(agencyScopes == null || agencyScopes.isEmpty()){
            return null;
        }
        return agencyScopes.get(0).getAgencyId();
    }

    /**
     * 百度地理编码（地址→经纬度），带 10 分钟本地缓存。
     * 仅缓存成功结果（非 null）；失败（百度不可用/超时）不缓存，便于后续重试恢复。
     * @param address 标准化后的地址字符串
     * @return "lng,lat" 或 null
     */
    private String getCoordinateCached(String address) {
        if (StringUtils.isBlank(address)) {
            return null;
        }
        String cached = coordinateCache.getIfPresent(address);
        if (cached != null) {
            return cached;
        }
        String coordinate = geoClient.geocode(address);
        if (coordinate != null) {
            coordinateCache.put(address, coordinate);
        }
        return coordinate;
    }

    /**
     * 百度反向地理编码（经纬度→区划信息），带 10 分钟本地缓存。
     * 仅缓存成功结果（非 null）；失败不缓存，便于后续重试恢复。
     * @param location 坐标字符串 "lng,lat"
     * @return 百度返回的 addressComponent Map 或 null
     */
    private Map getLocationByPositionCached(String location) {
        if (StringUtils.isBlank(location)) {
            return null;
        }
        Map cached = reverseGeoCache.getIfPresent(location);
        if (cached != null) {
            return cached;
        }
        Map result = geoClient.reverseGeocode(location);
        if (result != null) {
            reverseGeoCache.put(location, result);
        }
        return result;
    }

    /**
     * 获取坐标值
     * @param map
     * @return
     */
    private String getPoint(Map map){
        String lng = map.get("lng").toString();
        String lat = map.get("lat").toString();
        return lng + "," + lat;
    }

    /**
     * 根据订单获取对应的完整收件人地址信息
     * @param order   订单
     * @param areaMap 本批批量区划映射
     * @return
     */
    private String receiverFullAddress(OrderDTO order, Map<Long, AreaDTO> areaMap) {
        return buildFullAddress(areaMap, "收件人", order.getReceiverProvinceId(), order.getReceiverCityId(),
                order.getReceiverCountyId(), order.getReceiverAddress());
    }


}
