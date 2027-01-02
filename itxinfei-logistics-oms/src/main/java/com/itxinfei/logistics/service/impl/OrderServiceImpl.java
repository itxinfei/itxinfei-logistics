package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.PickupReminderDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OrderCargo;
import com.itxinfei.logistics.entity.OrderStatusHistory;
import com.itxinfei.logistics.entity.fact.AddressCheckResult;
import com.itxinfei.logistics.entity.fact.AddressRule;
import com.itxinfei.logistics.enums.OrderDeliveryMode;
import com.itxinfei.logistics.enums.OrderPaymentStatus;
import com.itxinfei.logistics.enums.OrderPickupType;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.OrderStatusTransitions;
import com.itxinfei.logistics.enums.OutletExceptionType;
import com.itxinfei.logistics.enums.PickupNoticeStatus;
import com.itxinfei.logistics.enums.PickupVerifyMethod;
import com.itxinfei.logistics.event.OrderPickupArrivedEvent;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.mq.EventPublisher;
import com.itxinfei.logistics.service.IRateCardService;
import com.itxinfei.logistics.service.IOrderFeeService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IOrderStatusHistoryService;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import com.itxinfei.logistics.service.ITimeSlotChargeService;
import com.itxinfei.logistics.service.SettlementService;
import com.itxinfei.logistics.service.support.PickupTimeSlotResolver;
import com.itxinfei.logistics.service.support.PickupVerifyAttemptGuard;
import com.itxinfei.logistics.service.dto.PickupVerifyCmd;
import com.itxinfei.logistics.service.dto.RateCardPriceResult;
import com.itxinfei.logistics.common.utils.PageQuery;
import org.kie.api.runtime.KieContainer;
import org.kie.api.runtime.KieSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单服务实现类
 */
@Slf4j
@Service
public class OrderServiceImpl extends ServiceImpl<OrderMapper, Order> implements IOrderService {

    // @Lazy：注入延迟代理，打破 OrderServiceImpl ↔ SettlementServiceImpl 的字段循环依赖。
    // settlementService.settle 仅在订单签收后的运行期回调（非启动期依赖），延迟解析不影响业务；
    // Spring Boot 2.6 起默认禁止循环引用，不加会导致容器启动报 BeanCurrentlyInCreationException。
    @Autowired
    @Lazy
    private SettlementService settlementService;

    // 结算待发箱：settle 失败时登记，由 XXL-Job 补偿重试（B-1）。
    // 实现侧对 SettlementService 已 @Lazy，此处不会再形成 OrderServiceImpl 的循环依赖。
    @Autowired
    private ISettlementOutboxService settlementOutboxService;

    // 编程式事务管理器：placeOrder 需把计价测距（百度 HTTP + Drools）放在事务外，
    // 只让落库段开短事务，避免外部慢调用长时间占用数据库连接（P1-#5）。
    @Autowired
    private PlatformTransactionManager transactionManager;

    // A-6 /《108》：到件通知事件发布器（markPickupArrive 事务提交后发送，失败只告警不阻塞入库）
    @Autowired
    private EventPublisher eventPublisher;

    private TransactionTemplate txTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    @Autowired
    private ReloadDroolsRulesService reloadDroolsRulesService;

    // 地理服务客户端（批3 收敛）：D-66② 计费距离源显式锁定百度实现，
    // 批4 切换展示地图厂商时不得静默改变计费源
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("baiduGeoClient")
    private GeoClient geoClient;

    // FIN-1.1 / POD-06 客户价格协议：Drools 之前优先匹配协议价（命中跳过规则引擎，未命中原路走 Drools）
    @Autowired
    @Lazy
    private com.itxinfei.logistics.service.IPriceAgreementService priceAgreementService;

    // 下单落库时的货物明细写入（FEAT-002：页面录单与批量导入共用 placeOrder，口径收口到服务层）
    @Autowired
    private com.itxinfei.logistics.service.IOrderCargoService orderCargoService;
    @Autowired
    private com.itxinfei.logistics.converter.OrderCargoConverter orderCargoConverter;
    @Autowired
    private com.itxinfei.logistics.converter.OrderConverter orderConverter;

    // FEAT-004 费率卡：协议价未命中后、Drools 之前匹配平台标准费率卡（fail-open，异常回落默认规则）
    @Autowired
    @Lazy
    private IRateCardService rateCardService;

    // FEAT-004：费率卡附加费分项下单落 oms_order_fee（source=自动）
    @Autowired
    @Lazy
    private IOrderFeeService orderFeeService;

    // K1 村级网点库存（《107》§SPEC-3.3）：订单改状态与 sys_org.current_stock 跨服务，
    // 事务内先落待发箱，提交后由 XXL-Job 补偿投递到 auth
    @Autowired
    private com.itxinfei.logistics.service.IOutletStockOutboxService outletStockOutboxService;

    // R2 业务指标埋点：下单/自提/妥投计数（MeterRegistry 经 actuator 自动装配，见 OrderMetrics）
    @Autowired
    private com.itxinfei.logistics.metrics.OrderMetrics orderMetrics;

    // C24 / 卡 A-2：取件时段归一（自由时间窗 → 字典 pickup_time_slot 的 value），
    // 下单/改单入口共用；无档位命中抛 400，字典缺失降级放行
    @Autowired
    private PickupTimeSlotResolver pickupTimeSlotResolver;

    // C24 / 卡 A-2：取件核销（9→10）事务提交后生成待审时段费（fail-open，失败不回滚核销）
    @Autowired
    private ITimeSlotChargeService timeSlotChargeService;

    // Q-V25 /《108》§3.2.1：双因子校验失败计数与锁定（订单维度 + 会员维度，阈值/窗口/锁定时长走配置），
    // 所有核销入口（客户自取、快递员端、网点代取）共用同一份计数
    @Autowired
    private PickupVerifyAttemptGuard pickupVerifyAttemptGuard;

    // 《112》末端节点数据源：订单状态流转历史（唯一收口在本类的 updateById，见下方埋点）
    @Autowired
    private IOrderStatusHistoryService orderStatusHistoryService;

    /**
     * 取当前操作人ID（请求头 userid，网关注入；非 Web 上下文返回 null）。
     *
     * <p>用于状态历史留痕；解析失败一律回落 null，绝不因日志需求影响订单更新。</p>
     */
    private Long currentOperatorId() {
        try {
            String userId = RequestContext.getUserId();
            return userId == null || userId.trim().isEmpty() ? null : Long.valueOf(userId.trim());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 修改订单（重写以接入状态流转校验）
     *
     * <p>所有订单状态变更（Feign 调用、管理端、司机/快递员端）最终都经过 {@code updateById}，
     * 因此在此统一校验状态流转合法性，仅当状态真正发生变化时才校验，
     * 避免普通字段更新被误拦截。</p>
     *
     * @param order 待更新的订单（需包含 id）
     * @return 是否更新成功；状态流转非法时返回 false 并记录错误日志
     */
    @Override
    public boolean updateById(Order order) {
        if (order == null || order.getId() == null) {
            log.warn("订单更新失败：订单ID为空");
            return false;
        }

        // 读取当前持久化状态，用于校验流转合法性
        Order existing = getById(order.getId());
        if (existing == null) {
            log.warn("订单[{}]不存在，无法更新", order.getId());
            return false;
        }

        // 状态维度校验（仅在 status 发生变化时校验；流转规则单源化至 OrderStatusTransitions，与 itxinfei-logistics-work 同源）
        Integer newStatus = order.getStatus();
        boolean statusChanged = newStatus != null && !newStatus.equals(existing.getStatus());
        if (statusChanged) {
            if (!OrderStatusTransitions.canTransition(existing.getStatus(), newStatus)) {
                log.error("订单[{}]状态流转非法：当前状态[{}]不能流转到[{}]",
                    order.getId(), existing.getStatus(), newStatus);
                return false;
            }
        }

        boolean updated;
        if (statusChanged) {
            // 并发控制（D6）：条件更新 where id=? and status=旧值，仅当库中状态未被并发改动时才写入。
            // 消除"读旧态→校验→写入"窗口内的状态倒退（如签收与取消互踩、6 倒回 5）。
            LambdaUpdateWrapper<Order> wrapper = new LambdaUpdateWrapper<>();
            wrapper.eq(Order::getId, order.getId())
                    .eq(Order::getStatus, existing.getStatus());
            updated = baseMapper.update(order, wrapper) > 0;
            if (!updated) {
                throw new XfException("订单[" + order.getId() + "]状态已被并发修改（期望当前状态["
                        + existing.getStatus() + "]，目标状态[" + newStatus + "]），请刷新后重试");
            }
        } else {
            updated = super.updateById(order);
        }

        // 《112》§3.2 末端节点数据源：状态真正变化才落一行历史（含「网点入库(4)」）。
        // 失败在 Recorder 内部降级为告警，不阻断状态变更——轨迹少一行可事后对账补，业务回滚代价更大。
        if (updated && statusChanged) {
            orderStatusHistoryService.record(order.getId(), existing.getStatus(), newStatus,
                    currentOperatorId(), OrderStatusHistory.SOURCE_UPDATE_BY_ID);
        }

        // 签收成功后触发结算：签收的 Feign 回写必经此处，是不依赖 MQ 配置的同步触发点，
        // 与交付事件 MQ 监听双触发；settle 为 REQUIRES_NEW 独立事务且幂等，不影响签收结果。
        // 失败不再静默：登记待发箱，由 XXL-Job 补偿重试（B-1），避免应收单永久缺失。
        if (updated && OrderStatus.RECEIVED.getCode().equals(newStatus)) {
            boolean settled = settlementService.settle(String.valueOf(order.getId()), null);
            if (!settled) {
                settlementOutboxService.publish(order.getId(), null);
            }
        }
        return updated;
    }

    @Override
    public boolean cancel(Long id, String reason) {
        // 不单独维护状态矩阵：updateById 会读取当前状态并校验 1~9 → 12 的合法流转
        Order order = new Order();
        order.setId(id);
        order.setStatus(OrderStatus.CANCELLED.getCode());
        order.setCancelReason(reason);
        order.setCancelTime(LocalDateTime.now());
        return updateById(order);
    }

    @Override
    public Order saveOrder(Order order) {
        // 主键走 MyBatis-Plus ASSIGN_ID（雪花），save 时自动赋值，无需手工生成
        order.setCreateTime(LocalDateTime.now());
        order.setPaymentStatus(OrderPaymentStatus.UNPAID.getStatus());
        checkPickupOrg(order);
        if (OrderPickupType.NO_PICKUP.getCode() == order.getPickupType()) {
            order.setStatus(OrderStatus.OUTLETS_SINCE_SENT.getCode());
        } else {
            order.setStatus(OrderStatus.PENDING.getCode());
        }
        save(order);
        orderMetrics.recordCreated();
        return order;
    }

    /**
     * 按外部单号查订单（FEAT-002 幂等判定；同租户由多租户插件自动收敛）
     */
    @Override
    public Order getByExternalNo(String externalNo) {
        if (org.apache.commons.lang3.StringUtils.isBlank(externalNo)) {
            return null;
        }
        return lambdaQuery().eq(Order::getExternalNo, externalNo)
                .last("limit 1").one();
    }

    /**
     * 下单（含计费、落库、货物明细；页面录单与批量导入共用）
     *
     * <p>与原 OrderController#save 语义保持一致，仅把入口从控制器收口到服务层，
     * 并追加 FEAT-002 的外部单号幂等（命中既有订单直接返回，不重复建单）。</p>
     */
    @Override
    public OrderDTO placeOrder(OrderDTO orderDTO) {
        log.info("[订单] 保存订单信息:{}", com.alibaba.fastjson2.JSON.toJSONString(orderDTO));
        if (orderDTO == null || orderDTO.getOrderCargoDto() == null) {
            log.warn("[订单] 保存失败：orderDTO或orderCargoDto为空");
            return null;
        }

        // FEAT-002 幂等：同租户同外部单号已存在 → 直接返回既有订单（唯一键并发冲突也回读）
        if (org.apache.commons.lang3.StringUtils.isNotBlank(orderDTO.getExternalNo())) {
            Order existing = getByExternalNo(orderDTO.getExternalNo());
            if (existing != null) {
                log.info("[订单] 外部单号[{}]已存在，幂等返回既有订单: id={}",
                        orderDTO.getExternalNo(), existing.getId());
                return orderConverter.toDto(existing);
            }
        }

        Map map = calculateAmount(orderDTO);
        if (map == null || map.get("orderDto") == null) {
            log.error("[订单] 计算运费失败，无法保存订单");
            return null;
        }
        log.info("实时计算运费:{}", map);
        orderDTO = (OrderDTO) map.get("orderDto");
        if ("sender error msg".equals(orderDTO.getSenderAddress())
                || "receiver error msg".equals(orderDTO.getReceiverAddress())) {
            log.warn("[订单] 地址校验失败，订单未入库: senderAddr={}, receiverAddr={}",
                    orderDTO.getSenderAddress(), orderDTO.getReceiverAddress());
            return orderDTO;
        }
        if (!map.containsKey("amount")) {
            log.error("[订单] 价格计算异常，未返回金额: orderId={}", orderDTO.getId());
            throw new XfException("运费计算结果异常，请稍后重试");
        }
        // DTO（String）转实体（Long/Integer），currentAgencyId→currentOrgId
        Order order = orderConverter.toEntity(orderDTO);
        // C24 / 卡 A-2：自由时间窗归一到字典档位（事务外、写库前）
        // 字典缺失→降级放行(null)；已配置但无档位命中→抛 400 拒绝下单
        order.setPickupTimeSlot(pickupTimeSlotResolver.resolve(
                orderDTO.getPickupStartTime(), orderDTO.getPickupEndTime()));
        // toEntity 之后再设置，确保预计到达时间不被空值覆盖
        order.setEstimatedArrivalTime(LocalDateTime.now().plus(2, ChronoUnit.DAYS));
        order.setAmount(new BigDecimal(map.get("amount").toString()));
        // 落库段独立短事务：计价测距（百度 HTTP + Drools）已在事务外完成，避免外部慢调用占住连接
        // orderDTO 前面被重新赋值过、非 effectively final，lambda 里改用 final 副本
        final OrderDTO pricedDto = orderDTO;
        try {
            txTemplate().executeWithoutResult(status -> persistOrder(order, pricedDto, map));
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发下两个请求同外部单号抢跑：唯一键 uk_tenant_external_no 兜底，回读既有订单按幂等处理
            if (org.apache.commons.lang3.StringUtils.isBlank(orderDTO.getExternalNo())) {
                throw e;
            }
            Order concurrent = getByExternalNo(orderDTO.getExternalNo());
            if (concurrent == null) {
                throw e;
            }
            log.warn("[订单] 外部单号[{}]并发写入冲突，回读既有订单: id={}",
                    orderDTO.getExternalNo(), concurrent.getId());
            return orderConverter.toDto(concurrent);
        }

        return orderConverter.toDto(order);
    }

    /**
     * 下单落库段（独立事务）：订单主表、货物明细、费率卡附加费、超区费。
     *
     * <p>从 {@link #placeOrder} 抽出，使「计价测距（两次百度 HTTP + Drools 规则引擎）」在事务外执行，
     * 事务只覆盖纯写库动作；写费用两项自身吞异常（失败不回滚订单），语义不变。</p>
     */
    private void persistOrder(Order order, OrderDTO orderDTO, Map feeMap) {
        saveOrder(order);
        log.info("订单信息入库:{}", order);

        // 订单入库后同步保存货物明细，避免订单缺少货物数据
        OrderCargoDto cargoDto = orderDTO.getOrderCargoDto();
        if (cargoDto != null) {
            OrderCargo orderCargo = orderCargoConverter.toEntity(cargoDto);
            orderCargo.setId(null);
            orderCargo.setOrderId(order.getId());
            orderCargo.setTransportOrderId(null);
            // 缺失总重量时按 重量×数量 兜底计算
            if (orderCargo.getTotalWeight() == null
                    && orderCargo.getWeight() != null && orderCargo.getQuantity() != null) {
                orderCargo.setTotalWeight(orderCargo.getWeight()
                        .multiply(BigDecimal.valueOf(orderCargo.getQuantity())));
            }
            orderCargoService.saveSelective(orderCargo);
            log.info("订单货物明细入库:{}", orderCargo);
        }

        // FEAT-004：费率卡附加费分项落 oms_order_fee（写入失败不回滚订单）
        writeRateCardFees(order.getId(), feeMap);
        // FEAT-024：超区自动落 OUT_AREA 附加费（金额取费用项配置；未配置/0 元只记日志）
        writeOutAreaFee(order.getId(), orderDTO.getOutArea(), order.getAmount());
    }

    /**
     * FEAT-004：把费率卡算出的附加费分项落到 oms_order_fee（source=自动，同 fee_code 幂等）。
     *
     * <p>仅 placeOrder 调用；写入异常只记日志、不抛——主运费金额不受影响，缺失分项可人工补录。</p>
     */
    @SuppressWarnings("unchecked")
    private void writeRateCardFees(Long orderId, Map feeMap) {
        Object feesObj = feeMap == null ? null : feeMap.get("fees");
        if (!(feesObj instanceof List<?>) || ((List<?>) feesObj).isEmpty()) {
            return;
        }
        String userId = RequestContext.getUserId();
        Long operatorId = org.apache.commons.lang3.StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
        try {
            orderFeeService.addAutoFees(orderId, (List<RateCardPriceResult.FeeAmount>) feesObj,
                    operatorId, RequestContext.getUserName());
        } catch (Exception e) {
            log.error("[订单] 费率卡附加费写入失败 orderId={}: {}", orderId, e.getMessage());
        }
    }

    /**
     * FEAT-024：超区费自动落库（写入失败不回滚订单）。
     *
     * <p>仅在下单 BFF 判定发件或收件地址超出机构作业范围时触发；金额取 oms_fee_item 的
     * OUT_AREA 配置，未配置/停用/0 元时不落明细（订单 out_area 标记仍保留，供人工复核）。</p>
     */
    private void writeOutAreaFee(Long orderId, Integer outArea, java.math.BigDecimal freightAmount) {
        if (!Integer.valueOf(1).equals(outArea)) {
            return;
        }
        String userId = RequestContext.getUserId();
        Long operatorId = org.apache.commons.lang3.StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
        try {
            orderFeeService.writeOutAreaFee(orderId, freightAmount, operatorId, RequestContext.getUserName());
        } catch (Exception e) {
            log.error("[订单] 超区费写入失败 orderId={}: {}", orderId, e.getMessage());
        }
    }

    /**
     * 自提点口径校验（VLG-03）：delivery_mode=2 必须指定自提点；非自提一律清空 pickup_org_id。
     * oms 不查组织表（不引 auth 依赖），组织类型校验在 BFF 下单入口完成。
     */
    private void checkPickupOrg(Order order) {
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(order.getDeliveryMode());
        if (selfPick && order.getPickupOrgId() == null) {
            throw new XfException("自提点自取订单必须指定自提点");
        }
        if (!selfPick) {
            order.setPickupOrgId(null);
        }
    }

    /**
     * 入自提点标记（VLG-03 批2）：仅 delivery_mode=2 且状态∈{待派送(8), 派送中(9)} 可入库。
     *
     * <p>订单状态不推进（保持 9/8），只写 pickup_arrive_time / pickup_operator_id；
     * 派件任务的 COMPLETED + sign_status=3 由 courier BFF 编排（oms 不跨模块写 work）。
     * 幂等：已有入库时间直接返回成功，重复入库不报错、不覆盖原操作员。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markPickupArrive(String orderId, String operatorId) {
        Long oid = IdUtils.parseOrNull(orderId);
        if (oid == null) {
            throw new XfException("订单ID格式错误");
        }
        Order order = getById(oid);
        if (order == null) {
            throw new XfException("订单不存在");
        }
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(order.getDeliveryMode());
        if (!selfPick || order.getPickupOrgId() == null) {
            throw new XfException("仅自提点自取订单可入自提点");
        }
        Integer status = order.getStatus();
        if (!OrderStatus.TO_BE_DISPATCHED.getCode().equals(status)
                && !OrderStatus.DISPATCHING.getCode().equals(status)) {
            throw new XfException("当前订单状态不可入自提点");
        }
        if (order.getPickupArriveTime() != null) {
            return;
        }
        // 取件码：入库时生成一次，后续幂等不再变（客户凭码自取）
        String pickupCode = order.getPickupCode();
        if (pickupCode == null || pickupCode.trim().isEmpty()) {
            pickupCode = String.valueOf(100000 + new java.security.SecureRandom().nextInt(900000));
        }
        // 直接按列更新：不走 updateById，避免把「状态未变」的普通字段更新误交状态机校验
        LocalDateTime arriveTime = LocalDateTime.now();
        lambdaUpdate()
                .set(Order::getPickupArriveTime, arriveTime)
                .set(Order::getPickupOperatorId, operatorId)
                .set(Order::getPickupCode, pickupCode)
                // A-6 /《108》§3.1：入库即置「已通知」，实际推送由下方事务提交后的事件驱动
                .set(Order::getPickupNoticeStatus, PickupNoticeStatus.NOTIFIED.getCode())
                .eq(Order::getId, order.getId())
                .update();
        // K1：包裹入自提点 → 网点库存 +1（与本方法同事务；幂等分支已提前 return，不会重复登记）
        outletStockOutboxService.publish(order.getPickupOrgId(), 1);
        orderMetrics.recordPickupArrive();
        // A-6 /《108》§3.1：事务提交后发到件事件（消费端推站内信/短信）；
        // 发送失败只记日志——通知属旁挂动作，不得回滚入库主流程
        publishPickupArrivedAfterCommit(orderId, order.getPickupOrgId(), arriveTime);
    }

    /**
     * 事务提交后发布到自提点事件（A-6 /《108》§3.1）：无事务上下文时立即发送。
     *
     * @param orderId     订单id（String 遗留口径）
     * @param pickupOrgId 自提点组织ID
     * @param arriveTime  入自提点时间
     */
    private void publishPickupArrivedAfterCommit(String orderId, Long pickupOrgId, LocalDateTime arriveTime) {
        Runnable publish = () -> {
            try {
                eventPublisher.publishOrderPickupArrived(
                        new OrderPickupArrivedEvent(orderId, pickupOrgId, arriveTime));
            } catch (Exception e) {
                log.error("[到件通知] 事件发布失败（不阻塞入库）: orderId={}", orderId, e);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish.run();
                }
            });
        } else {
            publish.run();
        }
    }

    /**
     * 去空白：null / 空串统一返回 null（A-6 核销入参归一）。
     *
     * @param value 原始值
     * @return 去除首尾空白后的值；空则 null
     */
    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    /**
     * 手机号后 4 位比对（A-6 /《108》§3.2.1 客户自取双因子）：忽略号码中的非数字字符。
     *
     * @param phone   库内明文手机号（oms 侧）
     * @param suffix  用户输入的后 4 位
     * @return 是否匹配
     */
    private static boolean phoneSuffixMatches(String phone, String suffix) {
        if (phone == null || suffix == null || suffix.length() != 4) {
            return false;
        }
        String digits = phone.replaceAll("[^0-9]", "");
        return digits.length() >= 4 && digits.endsWith(suffix);
    }

    /**
     * 自取核销校验失败的异常构造（Q-V25 /《108》§3.2.1）：把剩余次数或锁定时长拼进提示。
     *
     * <p>正常客户打错一位时要知道还能试几次；达阈值后明确告知走人工核验路径，
     * 而不是只回一句「取件码不正确」让人反复试。</p>
     *
     * @param baseMsg 具体失败原因（取件码不正确 / 手机尾号与收件人不符）
     * @param state   本次登记后的计数状态
     * @return 待抛出的业务异常
     */
    private static XfException pickupVerifyFailure(String baseMsg,
                                                   PickupVerifyAttemptGuard.PickupAttemptState state) {
        if (state.locked()) {
            return new XfException(baseMsg + "；失败次数已达上限，已锁定 " + state.remainMinutes()
                    + " 分钟，请联系自提点工作人员核验身份后到店取件");
        }
        if (!state.degraded() && state.remainingAttempts() > 0
                && state.remainingAttempts() != Integer.MAX_VALUE) {
            return new XfException(baseMsg + "；还可尝试 " + state.remainingAttempts() + " 次");
        }
        return new XfException(baseMsg);
    }

    /**
     * 自取核销（VLG-03 批3，A-6 /《108》§3.2 扩展）：已入库的自提件由客户或网点人员确认取件。
     *
     * <p>订单 9→10：走 {@link #updateById(Order)}，复用状态机矩阵校验并触发签收后结算；
     * 随后写 pickup_verify_time / pickup_verifier_id 留痕，并按调用方式补核销方式与通知状态。</p>
     *
     * <h3>核销方式判定（A-6 新增）</h3>
     * <ul>
     *   <li>PROXY（网点代取）：请求带 confirmerName/confirmerPhone 任一即进入本档，姓名 + 手机号 + 现场照片三者必填；</li>
     *   <li>PICKUP_CODE_PHONE（取件码 + 手机尾号）：客户自取档，phoneSuffix 必填（恰好 4 位）且须与收件人手机号后 4 位一致——2026-12-28 拍板强制双因子；</li>
     *   <li>PICKUP_CODE（仅取件码）：枚举保留兼容历史数据，新请求不再命中该档。</li>
     * </ul>
     * <h3>失败计数与锁定（Q-V25，2026-12-31 落地）</h3>
     * <p>取件码或手机尾号校验失败都会计入 {@link PickupVerifyAttemptGuard}（订单维度 + 会员维度，两者任一达阈值即锁），
     * 达 {@code itxinfei-logistics.pickup-verify.max-fail-count}（默认 5）次后锁定 {@code lock-minutes}（默认 30）分钟；
     * 锁定期间在比对取件码之前直接拒绝，不给继续枚举码空间的机会；核销成功即清空计数。</p>
     * <p>已签收幂等返回；失败抛 {@link XfException}。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void verifyPickupArrive(PickupVerifyCmd cmd) {
        if (cmd == null) {
            throw new XfException("核销参数不能为空");
        }
        String orderId = trimToNull(cmd.getOrderId());
        String verifierId = trimToNull(cmd.getVerifierId());
        String pickupCode = trimToNull(cmd.getPickupCode());
        String phoneSuffix = trimToNull(cmd.getPhoneSuffix());
        String confirmerName = trimToNull(cmd.getConfirmerName());
        String confirmerPhone = trimToNull(cmd.getConfirmerPhone());
        String confirmPhoto = trimToNull(cmd.getConfirmPhoto());
        Long oid = IdUtils.parseOrNull(orderId);
        if (oid == null) {
            throw new XfException("订单ID格式错误");
        }
        Order order = getById(oid);
        if (order == null) {
            throw new XfException("订单不存在");
        }
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(order.getDeliveryMode());
        if (!selfPick || order.getPickupOrgId() == null) {
            throw new XfException("仅自提点自取订单可核销");
        }
        if (order.getPickupArriveTime() == null) {
            throw new XfException("包裹尚未入自提点，不能核销");
        }
        Integer status = order.getStatus();
        if (OrderStatus.RECEIVED.getCode().equals(status)) {
            return; // 幂等：已核销过
        }
        if (!OrderStatus.DISPATCHING.getCode().equals(status)) {
            throw new XfException("当前订单状态不可核销");
        }
        // Q-V25：锁定判定必须在取件码比对之前——锁定期间不再消耗码空间，也不再泄露「码对不对」
        Long memberId = order.getMemberId();
        PickupVerifyAttemptGuard.PickupAttemptState attemptState =
                pickupVerifyAttemptGuard.check(order.getId(), memberId);
        if (attemptState.locked()) {
            throw new XfException("取件码校验失败次数过多，已锁定，请 " + attemptState.remainMinutes()
                    + " 分钟后重试；或联系自提点工作人员核验身份后到店取件");
        }
        // 取件码校验：必填且须与入库时生成的码一致（VLG-03 补强；三种核销方式均要求）
        if (order.getPickupCode() == null || order.getPickupCode().trim().isEmpty()) {
            throw new XfException("该订单缺少取件码，请联系自提点");
        }
        if (pickupCode == null || !order.getPickupCode().equals(pickupCode)) {
            // 失败计数写 Redis，不随事务回滚（本方法是 @Transactional，异常会回滚订单侧写入）
            throw pickupVerifyFailure("取件码不正确",
                    pickupVerifyAttemptGuard.recordFailure(order.getId(), memberId));
        }

        // A-6 /《108》§3.2.1：按携带字段判定核销方式，并补齐该方式的必要证据
        String verifyMethod;
        if (confirmerName != null || confirmerPhone != null) {
            // 网点代取：姓名 + 手机号 + 现场照片缺一不可，防止冒领后无从追溯
            if (confirmerName == null || confirmerPhone == null || confirmPhoto == null) {
                throw new XfException("网点代取须填写代取人姓名、手机号并上传现场照片");
            }
            verifyMethod = PickupVerifyMethod.PROXY.getCode();
        } else {
            // 客户自取：取件码 + 手机尾号为双因子，缺一不可（2026-12-28 用户拍板「强制」）。
            // PICKUP_CODE 单因子档仅保留给历史数据兼容，不再由新请求命中。
            if (phoneSuffix == null) {
                throw new XfException("请填写收件人手机号后 4 位");
            }
            if (!phoneSuffixMatches(order.getReceiverPhone(), phoneSuffix)) {
                throw pickupVerifyFailure("手机尾号与收件人不符",
                        pickupVerifyAttemptGuard.recordFailure(order.getId(), memberId));
            }
            verifyMethod = PickupVerifyMethod.PICKUP_CODE_PHONE.getCode();
        }

        // 状态推进 9→10（状态机校验 + 签收后结算在 updateById 内完成）
        Order statusUpdate = new Order();
        statusUpdate.setId(order.getId());
        statusUpdate.setStatus(OrderStatus.RECEIVED.getCode());
        updateById(statusUpdate);

        // Q-V25：核销成功清空两维度失败计数，避免历史失败影响后续取件
        pickupVerifyAttemptGuard.clear(order.getId(), memberId);

        // 核销留痕（A-6）：时间/操作人/核销方式，并把到件通知置为「已取走」，7/14 天提醒任务据此跳过
        LambdaUpdateWrapper<Order> verifyUpdate = new LambdaUpdateWrapper<>();
        verifyUpdate.set(Order::getPickupVerifyTime, LocalDateTime.now())
                .set(Order::getPickupVerifierId, verifierId)
                .set(Order::getPickupVerifyMethod, verifyMethod)
                .set(Order::getPickupNoticeStatus, PickupNoticeStatus.PICKED.getCode());
        if (PickupVerifyMethod.PROXY.getCode().equals(verifyMethod)) {
            verifyUpdate.set(Order::getConfirmPhoto, confirmPhoto)
                    .set(Order::getConfirmerStaffId, verifierId)
                    .set(Order::getPickupConfirmerName, confirmerName)
                    .set(Order::getPickupConfirmerPhone, confirmerPhone);
        }
        baseMapper.update(null, verifyUpdate.eq(Order::getId, order.getId()));

        // K1：取件核销 → 网点库存 -1（已签收的幂等分支在上面 return，不会重复登记）
        outletStockOutboxService.publish(order.getPickupOrgId(), -1);
        orderMetrics.recordPickupVerify();

        // C24 / 卡 A-2：取件核销（9→10）事务提交后生成待审时段费（bill_no=TS{订单id} 幂等）；
        // 服务内部 fail-open，异常只记日志，不回滚核销主流程
        publishTimeSlotChargeAfterCommit(order.getId(), verifierId);
    }

    /**
     * 事务提交后触发生成时段费（C24 / 卡 A-2）：无事务上下文时立即执行。
     *
     * @param orderId    订单ID
     * @param verifierId 核销操作人（String 遗留口径，可空；客户自取时为空）
     */
    private void publishTimeSlotChargeAfterCommit(Long orderId, String verifierId) {
        Runnable charge = () -> timeSlotChargeService.chargeOnPickupVerify(
                orderId, IdUtils.parseOrNull(verifierId));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    charge.run();
                }
            });
        } else {
            charge.run();
        }
    }

    /**
     * 扫描并置位超期未取的自提件（A-6 /《108》§3.1）。
     *
     * <p>阈值分档：满 7 天 0→1；满 14 天 1→2；超过 14 天 2→3 并置 {@code outlet_exception=2}。
     * 只捞「自提点自取 + 已入库 + 状态仍为待派送/派送中」的单，逐条 CAS（条件带旧状态）保证
     * 多实例并发下不重复催；返回真正跃迁的订单供调用方发短信。</p>
     *
     * <p>刻意不加 {@code @Transactional}：逐条独立提交，避免一条异常让整轮回滚、下轮重复扫同一批。</p>
     *
     * @param overdueDays 已滞留天数阈值（7 / 14 / 大于 14）
     * @param limit       单轮最大处理条数（钳制 1~500）
     * @return 本轮成功跃迁的订单；无则空列表
     */
    @Override
    public List<PickupReminderDTO> scanAndMarkPickupOverdue(int overdueDays, int limit) {
        int size = limit <= 0 ? 200 : Math.min(limit, 500);

        int fromStatus;
        int toStatus;
        boolean markReturn;
        if (overdueDays < 14) {
            fromStatus = PickupNoticeStatus.NOTIFIED.getCode();
            toStatus = PickupNoticeStatus.REMIND_7D.getCode();
            markReturn = false;
        } else if (overdueDays == 14) {
            fromStatus = PickupNoticeStatus.REMIND_7D.getCode();
            toStatus = PickupNoticeStatus.REMIND_14D.getCode();
            markReturn = false;
        } else {
            fromStatus = PickupNoticeStatus.REMIND_14D.getCode();
            toStatus = PickupNoticeStatus.RETURN_TRIGGERED.getCode();
            markReturn = true;
        }

        LocalDateTime threshold = LocalDateTime.now().minusDays(overdueDays);
        List<Order> orders = lambdaQuery()
                .eq(Order::getDeliveryMode, OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode())
                .eq(Order::getPickupNoticeStatus, fromStatus)
                .isNotNull(Order::getPickupArriveTime)
                .le(Order::getPickupArriveTime, threshold)
                .in(Order::getStatus, OrderStatus.TO_BE_DISPATCHED.getCode(),
                        OrderStatus.DISPATCHING.getCode())
                .last("limit " + size)
                .list();

        List<PickupReminderDTO> reminded = new ArrayList<>(orders.size());
        for (Order order : orders) {
            LambdaUpdateWrapper<Order> update = new LambdaUpdateWrapper<>();
            update.set(Order::getPickupNoticeStatus, toStatus);
            if (markReturn) {
                // 退回标记：按 2026-12-28 拍板只置字段，不回写订单状态（状态机无 9→8 边）
                update.set(Order::getOutletException, OutletExceptionType.RETURN.getCode());
            }
            update.eq(Order::getId, order.getId())
                    .eq(Order::getPickupNoticeStatus, fromStatus);
            if (baseMapper.update(null, update) <= 0) {
                continue; // 被其它实例抢到，跳过
            }
            PickupReminderDTO dto = new PickupReminderDTO();
            dto.setOrderId(String.valueOf(order.getId()));
            dto.setOrderNo(order.getOrderNo());
            dto.setReceiverName(order.getReceiverName());
            dto.setReceiverPhone(order.getReceiverPhone());
            dto.setMemberId(order.getMemberId() == null ? null : String.valueOf(order.getMemberId()));
            dto.setPickupCode(order.getPickupCode());
            dto.setPickupOrgId(order.getPickupOrgId() == null ? null
                    : String.valueOf(order.getPickupOrgId()));
            dto.setPickupArriveTime(order.getPickupArriveTime());
            dto.setPickupNoticeStatus(toStatus);
            reminded.add(dto);
        }
        return reminded;
    }

    /**
     * 妥投状态写入（C2 / SIG-006）：订单推进到 已签收(10)/拒收(11)，幂等且可重入。
     *
     * <p>与 {@link #verifyPickupArrive} 的区别：那条只允许 9→10，本条要兼容快递员在
     * 网点直接签收/拒收时订单仍停在 网点出库(7)/待派送(8) 的情况——先补「派送中(9)」
     * 中间态再写终态，避免跨级写入被状态机拒绝。两次写都在同一事务内，失败整体回滚，
     * 补偿重试时重新读当前状态再决定，不会重复触发结算（settle 自身亦幂等）。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void signForDelivery(String orderId, boolean signed) {
        Long oid = IdUtils.parseOrNull(orderId);
        if (oid == null) {
            throw new XfException("订单ID格式错误");
        }
        Order order = getById(oid);
        if (order == null) {
            throw new XfException("订单不存在");
        }
        Integer current = order.getStatus();
        int target = signed ? OrderStatus.RECEIVED.getCode() : OrderStatus.REJECTION.getCode();
        // 幂等：已到本次目标终态直接返回（补偿重试命中已成功的写入）
        if (target == current) {
            return;
        }
        // 不可重试：已到其它终态（含对方终态），状态不可逆，交人工处理
        if (OrderStatus.RECEIVED.getCode().equals(current)
                || OrderStatus.REJECTION.getCode().equals(current)
                || OrderStatus.CANCELLED.getCode().equals(current)) {
            throw new XfException("订单已是终态[" + current + "]，不能" + (signed ? "签收" : "拒收"), 409);
        }
        // 前置流转：仅 网点出库(7)/待派送(8) 允许补「派送中(9)」（状态机矩阵 7→9、8→9 放行）；
        // 其余非派送中状态（1~6）跨级写终态必被状态机拒绝，必须显式报错，不能静默返回成功
        if (!OrderStatus.DISPATCHING.getCode().equals(current)) {
            if (!OrderStatus.OUTLETS_EX_WAREHOUSE.getCode().equals(current)
                    && !OrderStatus.TO_BE_DISPATCHED.getCode().equals(current)) {
                throw new XfException("订单当前状态[" + current + "]不支持妥投", 409);
            }
            if (!updateById(newStatusUpdate(order.getId(), OrderStatus.DISPATCHING.getCode()))) {
                throw new XfException("订单状态推进到派送中失败（当前[" + current + "]）", 409);
            }
        }
        // 终态写入同样必须校验结果：updateById 对非法流转/并发冲突返回 false 或抛异常，
        // 忽略返回值会让上游（work 签收编排）把「订单没写进去」误判为成功，造成三方不一致
        if (!updateById(newStatusUpdate(order.getId(), target))) {
            throw new XfException("订单状态写入失败（当前[" + current + "]→目标[" + target + "]）", 409);
        }
        // R2 业务指标：妥投成功计数（幂等提前 return 的分支不到此处，重投不双计）
        orderMetrics.recordDelivered(signed);
    }

    /**
     * 构造只带 id + 目标状态的订单更新体（状态机与条件写的最小入参）。
     */
    private Order newStatusUpdate(Long id, Integer status) {
        Order update = new Order();
        update.setId(id);
        update.setStatus(status);
        return update;
    }

    @Override
    public IPage<Order> findByPage(Integer page, Integer pageSize, Order order) {
        Page<Order> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<Order> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        if (order.getId() != null) {
            lambdaQueryWrapper.eq(Order::getId, order.getId());
        }
        if (order.getStatus() != null) {
            lambdaQueryWrapper.eq(Order::getStatus, order.getStatus());
        }
        // 状态集合筛选（in 查询；空=不筛，与 pageLikeForCustomer 同口径）
        if (order.getStatusList() != null && !order.getStatusList().isEmpty()) {
            lambdaQueryWrapper.in(Order::getStatus, order.getStatusList());
        }
        if (order.getPaymentStatus() != null) {
            lambdaQueryWrapper.eq(Order::getPaymentStatus, order.getPaymentStatus());
        }
        //发件人信息
        if (order.getSenderName() != null && !order.getSenderName().isEmpty()) {
            lambdaQueryWrapper.like(Order::getSenderName, order.getSenderName());
        }
        if (order.getSenderPhone() != null && !order.getSenderPhone().isEmpty()) {
            lambdaQueryWrapper.like(Order::getSenderPhone, order.getSenderPhone());
        }
        if (order.getSenderProvinceId() != null) {
            lambdaQueryWrapper.eq(Order::getSenderProvinceId, order.getSenderProvinceId());
        }
        if (order.getSenderCityId() != null) {
            lambdaQueryWrapper.eq(Order::getSenderCityId, order.getSenderCityId());
        }
        if (order.getSenderCountyId() != null) {
            lambdaQueryWrapper.eq(Order::getSenderCountyId, order.getSenderCountyId());
        }
        // 村级快递（P1）：按乡镇/村精确筛选，可空不参与过滤
        if (order.getSenderTownId() != null) {
            lambdaQueryWrapper.eq(Order::getSenderTownId, order.getSenderTownId());
        }
        if (order.getSenderVillageId() != null) {
            lambdaQueryWrapper.eq(Order::getSenderVillageId, order.getSenderVillageId());
        }
        //收件人信息
        if (order.getReceiverName() != null && !order.getReceiverName().isEmpty()) {
            lambdaQueryWrapper.like(Order::getReceiverName, order.getReceiverName());
        }
        if (order.getReceiverPhone() != null && !order.getReceiverPhone().isEmpty()) {
            lambdaQueryWrapper.like(Order::getReceiverPhone, order.getReceiverPhone());
        }
        if (order.getReceiverProvinceId() != null) {
            lambdaQueryWrapper.eq(Order::getReceiverProvinceId, order.getReceiverProvinceId());
        }
        if (order.getReceiverCityId() != null) {
            lambdaQueryWrapper.eq(Order::getReceiverCityId, order.getReceiverCityId());
        }
        if (order.getReceiverCountyId() != null) {
            lambdaQueryWrapper.eq(Order::getReceiverCountyId, order.getReceiverCountyId());
        }
        // 村级快递（P1）：按乡镇/村精确筛选，可空不参与过滤
        if (order.getReceiverTownId() != null) {
            lambdaQueryWrapper.eq(Order::getReceiverTownId, order.getReceiverTownId());
        }
        if (order.getReceiverVillageId() != null) {
            lambdaQueryWrapper.eq(Order::getReceiverVillageId, order.getReceiverVillageId());
        }
        //下单时间范围（create_time 范围过滤，仪表盘日期下钻用）
        if (order.getStartTime() != null) {
            lambdaQueryWrapper.ge(Order::getCreateTime, order.getStartTime());
        }
        if (order.getEndTime() != null) {
            lambdaQueryWrapper.le(Order::getCreateTime, order.getEndTime());
        }
        lambdaQueryWrapper.orderBy(true, false, Order::getId);
        return page(iPage, lambdaQueryWrapper);
    }

    @Override
    public List<Order> findAll(List<Long> ids) {
        LambdaQueryWrapper<Order> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        if (ids != null && ids.size() > 0) {
            lambdaQueryWrapper.in(Order::getId, ids);
        }
        lambdaQueryWrapper.orderBy(true, false, Order::getId);
        return list(lambdaQueryWrapper);
    }

    @Override
    public IPage<Order> pageLikeForCustomer(OrderSearchDTO orderSearchDTO) {

        Integer page = orderSearchDTO.getPage();
        Integer pageSize = orderSearchDTO.getPageSize();

        IPage<Order> ipage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));

        LambdaQueryWrapper<Order> orderQueryWrapper = new LambdaQueryWrapper<>();
        Long searchId = IdConverter.toLong(orderSearchDTO.getId());
        Long searchMemberId = IdConverter.toLong(orderSearchDTO.getMemberId());
        orderQueryWrapper.eq(searchId != null, Order::getId, searchId);
        // 关键字对雪花ID做模糊匹配（MySQL 隐式将 BIGINT 转字符串比较）
        orderQueryWrapper.like(orderSearchDTO.getKeyword() != null
                        && !orderSearchDTO.getKeyword().isEmpty(),
                Order::getId, orderSearchDTO.getKeyword());
        orderQueryWrapper.eq(searchMemberId != null, Order::getMemberId, searchMemberId);
        orderQueryWrapper.eq(orderSearchDTO.getReceiverPhone() != null
                        && !orderSearchDTO.getReceiverPhone().isEmpty(),
                Order::getReceiverPhone, orderSearchDTO.getReceiverPhone());
        // 状态档位筛选：显式 code 列表 in 查询（映射由 status-filters 端点下发，禁区间判断）
        List<Integer> statusList = orderSearchDTO.getStatusList();
        orderQueryWrapper.in(statusList != null && !statusList.isEmpty(),
                Order::getStatus, statusList);
        orderQueryWrapper.orderByDesc(Order::getCreateTime);
        return page(ipage, orderQueryWrapper);
    }

    /**
     * 计算订单价格
     *
     * @param orderDTO 订单信息
     * @return 计费结果
     */
    @Override
    public Map calculateAmount(OrderDTO orderDTO) {
        //计算订单距离
        orderDTO = this.getDistance(orderDTO);

        if ("sender error msg".equals(orderDTO.getSenderAddress())
                || "receiver error msg".equals(orderDTO.getReceiverAddress())) {
            //地址解析失败，直接返回
            Map map = new HashMap();
            map.put("amount", "0");
            map.put("errorMsg", "无法计算订单距离和订单价格，请输入真实地址");
            map.put("orderDto", orderDTO);
            return map;
        }

        if (orderDTO.getOrderCargoDto() == null || orderDTO.getDistance() == null) {
            log.warn("[订单价格计算] 参数不完整: orderCargoDto={}, distance={}",
                orderDTO.getOrderCargoDto(), orderDTO.getDistance());
            return null;
        }

        // FIN-1.1 / POD-06：协议价优先（fail-open——协议匹配异常不阻塞，回落 Drools 保业务连续）
        Map agreementMap = tryCalculateByAgreement(orderDTO);
        if (agreementMap != null) {
            return agreementMap;
        }

        // FEAT-004：协议价未命中后尝试平台费率卡（区域+重量段），同样 fail-open 回落 Drools。
        // 附加费分项随结果带回，由 placeOrder 落 oms_order_fee；其余调用方忽略该键不受影响。
        Map rateCardMap = tryCalculateByRateCard(orderDTO);
        if (rateCardMap != null) {
            return rateCardMap;
        }

        KieContainer container = reloadDroolsRulesService.getKieContainer();
        if (container == null) {
            log.error("[订单价格计算] Drools规则引擎未初始化，无法计算订单价格");
            return null;
        }
        AddressCheckResult addressCheckResult = new AddressCheckResult();
        AddressRule addressRule = new AddressRule();
        KieSession session = null;
        try {
            session = container.newKieSession();
            //设置Fact对象
            if (orderDTO.getOrderCargoDto() != null && orderDTO.getOrderCargoDto().getTotalWeight() != null) {
                addressRule.setTotalWeight(orderDTO.getOrderCargoDto().getTotalWeight().doubleValue());
            }
            if (orderDTO.getDistance() != null) {
                addressRule.setDistance(orderDTO.getDistance().doubleValue());
            }

            //将对象加入到工作内存
            session.insert(addressRule);

            session.insert(addressCheckResult);

            int i = session.fireAllRules();
            log.info("触发了{}条规则", i);
        } finally {
            if (session != null) {
                session.destroy();
            }
        }

        if (addressCheckResult.isPostCodeResult()) {
            log.info("规则匹配成功,订单价格为：{}", addressCheckResult.getResult());
            orderDTO.setAmount(new BigDecimal(addressCheckResult.getResult()));
            // FEAT-003：默认规则计价快照（版本标识用于账单追溯"按哪版规则计的价"）
            orderDTO.setPriceBasis(com.itxinfei.logistics.entity.Order.PRICE_BASIS_RULE);
            orderDTO.setRuleVersion(reloadDroolsRulesService.getRuleVersion());
            // 无协议走规则属正常计价，不算回落；有协议未命中/异常才保留提示
            if (com.itxinfei.logistics.entity.Order.FALLBACK_NO_AGREEMENT.equals(orderDTO.getFallbackReason())) {
                orderDTO.setFallbackReason(null);
            }
            Map map = new HashMap();
            map.put("orderDto", orderDTO);
            map.put("amount", addressCheckResult.getResult());
            // ORD-03：按规则计价的明细（首重/续重/金额），供试算展示与对账追溯。
            // 总重缺失（如 EMS 批量收件只传 weight×quantity，未填 totalWeight）时不组装明细，避免 NPE。
            BigDecimal totalWeight = orderDTO.getOrderCargoDto().getTotalWeight();
            if (totalWeight != null) {
                Map<String, Object> priceDetail = buildRulePriceDetail(
                        totalWeight,
                        addressRule.getFirstWeight(), addressRule.getFirstFee(), addressRule.getContinuedFee(),
                        orderDTO.getAmount(), orderDTO.getRuleVersion());
                orderDTO.setPriceDetail(priceDetail);
                map.put("priceDetail", priceDetail);
            }

            return map;
        }

        return null;
    }

    /**
     * ORD-03：组装规则引擎计价的运费明细。
     * 续重重量与 DroolsRulesServiceImpl.calcFee 口径一致：floor(max(0, 总重 - 首重))。
     */
    static Map<String, Object> buildRulePriceDetail(BigDecimal totalWeight,
                                                    double firstWeightVal, double firstFeeVal, double continuedFeeVal,
                                                    BigDecimal amount, String ruleVersion) {
        BigDecimal firstWeight = BigDecimal.valueOf(firstWeightVal);
        BigDecimal firstFee = BigDecimal.valueOf(firstFeeVal);
        BigDecimal continuedFee = BigDecimal.valueOf(continuedFeeVal);
        BigDecimal continuedWeight = totalWeight.subtract(firstWeight).max(BigDecimal.ZERO).setScale(0, RoundingMode.DOWN);
        BigDecimal continuedFeeAmount = continuedFee.multiply(continuedWeight);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("priceBasis", Order.PRICE_BASIS_RULE);
        detail.put("totalWeight", totalWeight);
        detail.put("firstWeight", firstWeight);
        detail.put("firstFee", firstFee);
        detail.put("continuedWeight", continuedWeight);
        detail.put("continuedFee", continuedFee);
        detail.put("continuedFeeAmount", continuedFeeAmount);
        detail.put("amount", amount);
        detail.put("ruleVersion", ruleVersion);
        return detail;
    }

    /**
     * FIN-1.1 / POD-06 客户价格协议优先计费（2026-10-19 第一期定稿）
     *
     * <p>命中协议（客户+重量段+业务日期）→ 直接按协议价返回（跳过 Drools），
     * 返回 Map 形态与规则引擎分支一致（orderDto+amount）；未命中/无客户身份/匹配异常 →
     * 返回 null 原路走 Drools（fail-open，散客与既有单据完全不受影响）。</p>
     */
    private Map tryCalculateByAgreement(OrderDTO orderDTO) {
        try {
            if (orderDTO.getMemberId() == null || orderDTO.getMemberId().isEmpty()) {
                // 无客户身份（散客）：正常走规则，不记回落
                return null;
            }
            Long memberId = IdConverter.toLong(orderDTO.getMemberId());
            if (memberId == null) {
                return null;
            }
            BigDecimal totalWeight = orderDTO.getOrderCargoDto().getTotalWeight();
            // 业务日期=下单日期（试算时=当日）；按"业务日期命中版本"而非最新版本
            LocalDateTime businessTime = orderDTO.getCreateTime() != null ? orderDTO.getCreateTime() : LocalDateTime.now();
            com.itxinfei.logistics.entity.PriceAgreement agreement =
                    priceAgreementService.matchAgreement(memberId, totalWeight, businessTime.toLocalDate());
            if (agreement == null) {
                // 回落诊断：有协议但未命中（过期/未生效/重量段不符）才提示客户；没签协议是正常规则计价
                orderDTO.setFallbackReason(priceAgreementService.hasAnyAgreement(memberId)
                        ? com.itxinfei.logistics.entity.Order.FALLBACK_AGREEMENT_NOT_MATCHED
                        : com.itxinfei.logistics.entity.Order.FALLBACK_NO_AGREEMENT);
                return null;
            }
            BigDecimal amount = priceAgreementService.calcAgreementAmount(agreement, totalWeight);
            orderDTO.setAmount(amount);
            // FEAT-003：订单落价格来源快照，供账单追溯与客户端提示
            orderDTO.setPriceBasis(com.itxinfei.logistics.entity.Order.PRICE_BASIS_AGREEMENT);
            orderDTO.setHitAgreementId(agreement.getId());
            Map map = new HashMap();
            map.put("orderDto", orderDTO);
            map.put("amount", amount.toString());
            // ORD-03：协议价明细（计价依据 + 命中协议 + 金额）
            Map<String, Object> priceDetail = new LinkedHashMap<>();
            priceDetail.put("priceBasis", Order.PRICE_BASIS_AGREEMENT);
            priceDetail.put("amount", amount);
            priceDetail.put("agreementId", agreement.getId());
            orderDTO.setPriceDetail(priceDetail);
            map.put("priceDetail", priceDetail);
            return map;
        } catch (Exception e) {
            log.warn("[订单价格计算] 协议价匹配异常，回落默认规则计费: {}", e.getMessage());
            orderDTO.setFallbackReason(com.itxinfei.logistics.entity.Order.FALLBACK_AGREEMENT_ERROR);
            return null;
        }
    }

    /**
     * FEAT-004 平台费率卡计费（协议价之后、Drools 之前）。
     *
     * <p>命中已发布费率卡 → 基础运费写 orderDto.amount，price_basis=RATE_CARD、
     * rule_version=CARD:{cardNo}（账单可追溯）；附加费分项放进结果 Map 的 {@code fees} 键，
     * 由 placeOrder 落 oms_order_fee（source=自动）。未命中/无重量/匹配异常一律返回 null
     * fail-open 回落 Drools，不影响存量计价。</p>
     */
    private Map tryCalculateByRateCard(OrderDTO orderDTO) {
        try {
            if (orderDTO.getOrderCargoDto() == null
                    || orderDTO.getOrderCargoDto().getTotalWeight() == null) {
                return null;
            }
            RateCardPriceResult result = rateCardService.matchAndCalc(orderDTO);
            if (result == null || result.getAmount() == null) {
                return null;
            }
            orderDTO.setAmount(result.getAmount());
            orderDTO.setPriceBasis(com.itxinfei.logistics.entity.Order.PRICE_BASIS_RATE_CARD);
            // 无客户协议走费率卡属正常计价；清空协议回落诊断，避免客户端误提示
            if (com.itxinfei.logistics.entity.Order.FALLBACK_NO_AGREEMENT.equals(orderDTO.getFallbackReason())) {
                orderDTO.setFallbackReason(null);
            }
            Map map = new HashMap();
            map.put("orderDto", orderDTO);
            map.put("amount", result.getAmount().toString());
            if (result.getFees() != null && !result.getFees().isEmpty()) {
                map.put("fees", result.getFees());
            }
            // ORD-03：费率卡明细（计价依据 + 卡号 + 基础运费 + 附加费分项）
            Map<String, Object> priceDetail = new LinkedHashMap<>();
            priceDetail.put("priceBasis", Order.PRICE_BASIS_RATE_CARD);
            priceDetail.put("amount", result.getAmount());
            priceDetail.put("cardNo", result.getCardNo());
            priceDetail.put("fees", result.getFees());
            orderDTO.setPriceDetail(priceDetail);
            map.put("priceDetail", priceDetail);
            return map;
        } catch (Exception e) {
            log.warn("[订单价格计算] 费率卡匹配异常，回落默认规则计费: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 调用百度地图服务接口，根据寄件人地址和收件人地址计算订单距离
     *
     * @param orderDTO 订单信息
     * @return 订单信息
     */
    public OrderDTO getDistance(OrderDTO orderDTO) {
        //调用地理服务获取寄件人地址对应的坐标经纬度（契约序 lng,lat）
        String begin = geoClient.geocode(orderDTO.getSenderAddress());
        if (begin == null) {
            orderDTO.setSenderAddress("sender error msg");
            return orderDTO;
        }

        //调用地理服务获取收件人地址对应的坐标经纬度（契约序 lng,lat）
        String end = geoClient.geocode(orderDTO.getReceiverAddress());
        if (end == null) {
            orderDTO.setReceiverAddress("receiver error msg");
            return orderDTO;
        }

        Double distance = geoClient.drivingDistance(begin, end);
        if (distance == null) {
            // AK 未配置或百度服务异常：契约允许返 null，直接拆箱会 NPE 500；此处降级为空距离，
            // 由 calculateAmount 既有的 distance==null 分支给出可解释结果（《76》D11）
            log.warn("[订单距离计算] 驾车路线距离不可用（AK 未配置/服务异常），本次不计距离");
            orderDTO.setDistance(null);
            return orderDTO;
        }
        DecimalFormat decimalFormat = new DecimalFormat("#.##");
        String distanceStr = decimalFormat.format(distance / 1000);

        orderDTO.setDistance(new BigDecimal(distanceStr));

        return orderDTO;
    }
}
