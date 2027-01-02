package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderStatusHistoryDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OrderFee;
import com.itxinfei.logistics.service.IOrderFeeService;
import com.itxinfei.logistics.service.IOrderCargoService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IOrderStatusHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 订单内部端点（BFF 专用，VLG-03）
 *
 * <p>供无数据源的 BFF（courier/customer）经 Feign 调用：{@code /order/internal/**} 不经网关暴露
 * （网关无此路由），入站凭证由调用方 Feign 出站拦截器注入 Same-Token（同 itxinfei-logistics-dispatch
 * InternalEventController 口径）。</p>
 *
 * <p>承载「跨模块写编排」中属于 oms 自己的那几笔写：自提点入库标记（pickup/arrive）、
 * 妥投签收/拒收（sign）、自提核销（pickup/verify）、部分签收核减（partial-reduction，C20）。
 * 不代理 work/其它域，与《12》「oms 只写订单」的模块边界一致；其中 sign 由 work 的妥投补偿编排调用
 * （C2/SIG-006），失败经本地消息表重试，不在此处补偿。</p>
 */
@Slf4j
@RestController
@RequestMapping("/order/internal")
@Tag(name = "订单内部端点（BFF 专用）")
public class OrderInternalController {

    private final IOrderService orderService;
    private final IOrderFeeService orderFeeService;
    private final IOrderCargoService orderCargoService;
    private final IOrderStatusHistoryService orderStatusHistoryService;

    public OrderInternalController(IOrderService orderService, IOrderFeeService orderFeeService,
                                   IOrderCargoService orderCargoService,
                                   IOrderStatusHistoryService orderStatusHistoryService) {
        this.orderService = orderService;
        this.orderFeeService = orderFeeService;
        this.orderCargoService = orderCargoService;
        this.orderStatusHistoryService = orderStatusHistoryService;
    }

    /**
     * 入自提点标记：校验 delivery_mode=2 与状态∈{8,9} 后写 pickup_arrive_time / pickup_operator_id。
     * 订单状态不推进；幂等（重复调用返回成功）。
     */
    @Operation(summary = "入自提点标记（VLG-03 批2）")
    @PutMapping("/{id}/pickup/arrive")
    public Result pickupArrive(@PathVariable("id") String id, @RequestBody(required = false) Map<String, String> body) {
        String operatorId = body == null ? null : body.get("operatorId");
        if (operatorId == null || operatorId.isBlank()) {
            return Result.error(400, "操作员ID不能为空");
        }
        try {
            orderService.markPickupArrive(id, operatorId.trim());
            return Result.ok();
        } catch (XfException e) {
            log.warn("入自提点被拒 orderId={}, msg={}", id, e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("入自提点失败 orderId={}", id, e);
            return Result.error(500, "入自提点失败");
        }
    }

    /**
     * 到件提醒扫描（A-6 /《108》§3.1，dispatch OutletReminderJob 专用）。
     *
     * <p>按滞留天数原子推进 {@code pickup_notice_status} 并返回跃迁成功的订单（含通知字段）；
     * 调用方只负责发短信，本轮无待处理则返回空列表。</p>
     *
     * @param overdueDays 已滞留天数阈值（7 / 14 / 大于 14）
     * @param limit       单轮上限（服务端钳制 1~500，默认 200）
     * @return 本轮成功跃迁的订单
     */
    @Operation(summary = "到件提醒扫描（A-6）")
    @GetMapping("/pickup/remind-scan")
    public java.util.List<com.itxinfei.logistics.DTO.PickupReminderDTO> remindScan(
            @RequestParam("overdueDays") Integer overdueDays,
            @RequestParam(value = "limit", defaultValue = "200") Integer limit) {
        int days = overdueDays == null ? 7 : overdueDays;
        return orderService.scanAndMarkPickupOverdue(days, limit);
    }

    /**
     * 妥投状态写入（C2 / SIG-006）：订单推进到 已签收(10)/拒收(11)。
     *
     * <p>供 itxinfei-logistics-work 的签收编排调用（写编排下沉 work，详见
     * {@code SignApplyDTO} 注释）。幂等；不可重试的终态冲突返回业务码 409，
     * 由调用方直接判定失败，避免无意义补偿重试。</p>
     */
    @Operation(summary = "妥投状态写入（C2/SIG-006 内部端点）")
    @PutMapping("/{id}/sign")
    public Result sign(@PathVariable("id") String id, @RequestBody(required = false) Map<String, Object> body) {
        if (body == null || body.get("signed") == null) {
            return Result.error(400, "signed 不能为空");
        }
        boolean signed = Boolean.parseBoolean(String.valueOf(body.get("signed")));
        try {
            orderService.signForDelivery(id, signed);
            return Result.ok();
        } catch (XfException e) {
            log.warn("妥投状态写入被拒 orderId={}, code={}, msg={}", id, e.getCode(), e.getMessage());
            return Result.error(e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("妥投状态写入失败 orderId={}", id, e);
            return Result.error(500, "妥投状态写入失败");
        }
    }

    /**
     * 自取核销：已入库的自提件由客户确认取件，订单 9→10 并留痕；幂等。
     */
    @Operation(summary = "自取核销（VLG-03 批3）")
    @PutMapping("/{id}/pickup/verify")
    public Result pickupVerify(@PathVariable("id") String id, @RequestBody(required = false) Map<String, String> body) {
        String verifierId = body == null ? null : body.get("verifierId");
        if (verifierId == null || verifierId.isBlank()) {
            return Result.error(400, "核销人ID不能为空");
        }
        String pickupCode = body == null ? null : body.get("pickupCode");
        // A-6 /《108》§3.2.1：双因子与代取留痕字段，缺失即回落存量「仅取件码」模式
        com.itxinfei.logistics.service.dto.PickupVerifyCmd cmd =
                new com.itxinfei.logistics.service.dto.PickupVerifyCmd();
        cmd.setOrderId(id);
        cmd.setVerifierId(verifierId.trim());
        cmd.setPickupCode(pickupCode == null || pickupCode.isBlank() ? null : pickupCode.trim());
        cmd.setPhoneSuffix(norm(body == null ? null : body.get("phoneSuffix")));
        cmd.setConfirmerName(norm(body == null ? null : body.get("confirmerName")));
        cmd.setConfirmerPhone(norm(body == null ? null : body.get("confirmerPhone")));
        cmd.setConfirmPhoto(norm(body == null ? null : body.get("confirmPhoto")));
        try {
            orderService.verifyPickupArrive(cmd);
            return Result.ok();
        } catch (XfException e) {
            log.warn("自取核销被拒 orderId={}, msg={}", id, e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("自取核销失败 orderId={}", id, e);
            return Result.error(500, "自取核销失败");
        }
    }

    /**
     * 部分签收核减（C20 二期 PRORATE）：courier delivered 在「部分签收且 settle-mode=PRORATE」时调用，
     * 按 实收/计划 落一条负向附加费（不改 settle 全额，账单净额=全额×实收/计划）。幂等，非少收返回 deducted=false。
     */
    @Operation(summary = "部分签收核减（C20 PRORATE 内部端点）")
    @PostMapping("/{id}/partial-reduction")
    public Result partialReduction(@PathVariable("id") String id, @RequestBody(required = false) Map<String, Object> body) {
        if (body == null || body.get("receivedCount") == null) {
            return Result.error(400, "receivedCount 不能为空");
        }
        try {
            Long orderId = IdUtils.parseOrNull(id);
            if (orderId == null) {
                return Result.error(400, "orderId 须为数字");
            }
            // plan_quantity 后端权威：SUM(oms_order_cargo.quantity)，不信客户端上报（87 红线）；
            // 无货物明细按《87》§7.1 兜底 1，与 courier 侧同口径
            int rawPlanQty = orderCargoService.sumQuantityByOrderId(orderId);
            int planQty = rawPlanQty > 0 ? rawPlanQty : 1;
            if (rawPlanQty <= 0) {
                log.warn("[部分核减] 订单无有效货物件数，按基准1兜底: orderId={}", orderId);
            }
            int recvQty = Integer.parseInt(String.valueOf(body.get("receivedCount")));
            Object opId = body.get("operatorId");
            Long operatorId = opId == null || String.valueOf(opId).isBlank()
                    ? null : IdUtils.parseOrNull(opId);
            OrderFee fee = orderFeeService.applyPartialReduction(orderId, planQty, recvQty, operatorId, null);
            return Result.ok().put("deducted", fee != null).put("planQuantity", planQty);
        } catch (NumberFormatException e) {
            return Result.error(400, "参数格式非法（orderId/receivedCount 须为数字）");
        } catch (Exception e) {
            log.error("部分签收核减失败 orderId={}", id, e);
            return Result.error(500, "部分签收核减失败");
        }
    }

    /**
     * 取订单货物总件数（C20 计划件数后端权威源，87 红线）：SUM(oms_order_cargo.quantity)。
     * 供 courier/work 判定部分签收用，不信任客户端上报件数。
     */
    @Operation(summary = "订单货物总件数（C20 后端权威计划件数）")
    @GetMapping("/{id}/cargo-quantity")
    public Result cargoQuantity(@PathVariable("id") String id) {
        try {
            Long orderId = IdUtils.parseOrNull(id);
            if (orderId == null) {
                return Result.error(400, "orderId 须为数字");
            }
            int qty = orderCargoService.sumQuantityByOrderId(orderId);
            return Result.ok().put("data", qty);
        } catch (NumberFormatException e) {
            return Result.error(400, "orderId 须为数字");
        } catch (Exception e) {
            log.error("取货物总件数失败 orderId={}", id, e);
            return Result.error(500, "取货物总件数失败");
        }
    }

    /**
     * 批量取订单状态流转历史（《112》§SPEC-3.2 末端节点数据源；M7 批次11）。
     *
     * <p>供 BFF 生成 OUTLETS_WAREHOUSE（映射 OUTLET_ARRIVED）轨迹节点：取每单最后一次进入
     * 「网点入库(4)」的时间。一次 {@code IN} 查询，避免批量轨迹逐单调 Feign。</p>
     *
     * <p>租户由 OMS 租户插件按入站 tenantId 头过滤（Feign 出站拦截器透传），
     * 调用方无需自行收窄；越权面与既有内部端点一致（BFF 专用、不经网关暴露）。</p>
     *
     * @param orderIds 逗号分隔订单ID（去空、非法项忽略、保序去重）
     * @return 命中的历史行（按 change_time 升序）；无命中返回空列表
     */
    @Operation(summary = "批量取订单状态流转历史（末端节点数据源）")
    @GetMapping("/status-history")
    public List<OrderStatusHistoryDTO> statusHistory(
            @RequestParam(name = "orderIds", required = false) String orderIds) {
        List<Long> ids = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String part : StringUtils.split(orderIds, ',')) {
            Long id = IdUtils.parseOrNull(part);
            if (id != null && seen.add(String.valueOf(id))) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }
        return orderStatusHistoryService.listByOrderIds(ids).stream()
                .map(row -> {
                    OrderStatusHistoryDTO dto = new OrderStatusHistoryDTO();
                    dto.setOrderId(row.getOrderId());
                    dto.setFromStatus(row.getFromStatus());
                    dto.setToStatus(row.getToStatus());
                    dto.setChangeTime(row.getChangeTime());
                    dto.setOperatorId(row.getOperatorId());
                    dto.setSource(row.getSource());
                    return dto;
                })
                .collect(Collectors.toList());
    }

    /**
     * 去空白：null / 空串统一返回 null，避免空串进入核销方式判定（A-6）。
     *
     * @param value 原始值
     * @return 去除首尾空白后的值；空则 null
     */
    private String norm(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
