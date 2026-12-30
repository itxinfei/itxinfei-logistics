package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.PaymentOrder;
import com.itxinfei.logistics.enums.OrderPaymentStatus;
import com.itxinfei.logistics.mapper.PaymentOrderMapper;
import com.itxinfei.logistics.pay.PayChannel;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IPayService;
import com.itxinfei.logistics.service.IPaymentOrderService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一支付服务实现
 *
 * <p>创建支付单→按配置选择渠道预下单→回调验签→联动订单支付状态，
 * 支持微信/支付宝/模拟渠道，默认模拟渠道便于开发联调。</p>
 */
@Slf4j
@Service
public class PayServiceImpl implements IPayService {

    @Autowired
    private IPaymentOrderService paymentOrderService;

    @Autowired
    private PaymentOrderMapper paymentOrderMapper;

    @Autowired
    private IOrderService orderService;

    /**
     * 编程式事务管理器：退款渠道调用刻意放在事务外（避免外部 HTTP 拖长事务、
     * 也避免"渠道已退成功但本地事务回滚"的错账），仅把退款成功后的两处本地写
     * （支付单置已退款 + 订单联动已退款）收进同一个短事务，消除半更新窗口。
     */
    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate txTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    @Autowired
    private CustomIdGenerator idGenerator;

    /**
     * 渠道实现集合（Spring 按类型注入所有 PayChannel 实现）
     */
    @Autowired
    private List<PayChannel> payChannels;

    /**
     * 默认支付渠道（可通过配置 pay.channel 覆盖: wechat/alipay/mock）。
     * T-SEC-09/A4：故意不设默认值——由 {@link #initPayChannelGuard()} 在启动期闸门校验，
     * 生产环境空白或显式 mock 直接启动失败，防止真实交易落进模拟渠道。
     */
    @Value("${pay.channel:}")
    private String defaultChannel;

    @Autowired
    private Environment environment;

    /**
     * 支付渠道启动闸门（T-SEC-09/A4 fail-fast）：
     * <ul>
     *   <li>prod profile：pay.channel 空白 → 启动失败（禁止静默回落 mock）；</li>
     *   <li>prod profile：pay.channel=mock → 启动失败（模拟渠道不进生产）；</li>
     *   <li>非 prod（dev/test）：空白回落 mock 并告警，保持开发联调体验。</li>
     * </ul>
     */
    @PostConstruct
    void initPayChannelGuard() {
        boolean isProd = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        String channel = StringUtils.trimToNull(defaultChannel);
        if (isProd) {
            if (channel == null) {
                throw new IllegalStateException(
                        "生产环境必须显式配置 pay.channel（wechat/alipay），禁止空白回落模拟渠道");
            }
            if (PaymentOrder.CHANNEL_MOCK.equals(channel)) {
                throw new IllegalStateException("生产环境禁止配置 mock 模拟支付渠道（pay.channel=mock）");
            }
            // 真实渠道必须商户参数齐全：缺 AppID/私钥却放行，用户下单会拿到模拟参数，钱不会真扣
            PayChannel selected = resolveChannel(channel);
            if (selected != null && !selected.isConfigured()) {
                throw new IllegalStateException("生产环境支付渠道[" + channel
                        + "]商户参数未配置齐全（AppID/商户号/私钥/APIv3密钥等），拒绝启动");
            }
        } else if (channel == null) {
            log.warn("[支付] pay.channel 未配置，非生产环境回落 mock 模拟渠道（生产启动将直接失败）");
            defaultChannel = PaymentOrder.CHANNEL_MOCK;
        } else if (!PaymentOrder.CHANNEL_MOCK.equals(channel)) {
            // 非生产选了真实渠道但参数不全：不阻断启动（演示/联调常见），
            // 但必须把话说明白——此刻下单拿到的是模拟参数，不会真实扣款。
            PayChannel selected = resolveChannel(channel);
            if (selected != null && !selected.isConfigured()) {
                log.error("[支付] 渠道[{}]商户参数未配置齐全，下单将返回模拟参数、不会真实扣款（仅供演示联调）", channel);
            }
        }
    }

    /**
     * 创建支付（生成支付单并预下单）
     *
     * <p>事务口径（R-oms-arch-001 专项收口，与 {@link #refund} 同一范式）：
     * <ol>
     *   <li>订单校验、支付单复用查询全部在事务外；</li>
     *   <li>PENDING 支付单落库用短事务包起来（编程式），渠道预下单刻意放事务外——
     *       真实微信/支付宝渠道是 HTTP 调用，不能把数据库连接和事务拖长；</li>
     *   <li>预下单成功后单独回写 {@code prepay_params}；</li>
     *   <li>预下单失败时删除刚创建的 PENDING 单：{@code uk_order_id} 是 order_id 全局唯一，
     *       留单会导致该订单永远无法再次发起支付。复用已有单时只记日志不删，
     *       避免误删并发请求正在处理的支付单。</li>
     * </ol></p>
     *
     * @param orderId 订单ID
     * @return 支付单（含 prepayParams）；失败返回 null
     */
    @Override
    public PaymentOrder createPayment(String orderId) {
        // 对外保持 String 入参（路径参数/Feign），内部转雪花 Long 查库
        Long orderIdValue = IdConverter.toLong(orderId);
        if (orderIdValue == null) {
            log.warn("[支付] 非法订单ID，无法创建支付: orderId={}", orderId);
            return null;
        }
        Order order = orderService.getById(orderIdValue);
        if (order == null) {
            log.warn("[支付] 订单不存在，无法创建支付: orderId={}", orderId);
            return null;
        }
        // 已支付订单不允许重复支付
        if (OrderPaymentStatus.PAID.getStatus().equals(order.getPaymentStatus())) {
            log.warn("[支付] 订单已支付，拒绝重复创建: orderId={}", orderId);
            return null;
        }
        // 已存在待支付支付单则复用（口径与改造前一致：复用即返回，不重复预下单）
        LambdaQueryWrapper<PaymentOrder> existsWrapper = new LambdaQueryWrapper<>();
        existsWrapper.eq(PaymentOrder::getOrderId, orderIdValue)
            .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_PENDING);
        PaymentOrder existing = paymentOrderService.getOne(existsWrapper);
        if (existing != null) {
            return existing;
        }

        PayChannel channel = resolveChannel(defaultChannel);
        if (channel == null) {
            log.error("[支付] 未知支付渠道，无法创建支付单: channel={}", defaultChannel);
            return null;
        }

        PaymentOrder paymentOrder;
        boolean createdNow;
        try {
            PaymentOrder fresh = newPendingPaymentOrder(orderIdValue, order, channel);
            // 短事务只包「落库 PENDING 支付单」这一步，渠道调用不进来
            txTemplate().executeWithoutResult(status -> paymentOrderService.save(fresh));
            paymentOrder = fresh;
            createdNow = true;
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发创建同一订单支付单时，唯一索引(uk_order_id)兜底：复用已创建的支付单
            log.warn("[支付] 订单[{}]并发创建支付单被唯一索引拦截，复用已有支付单", orderId);
            LambdaQueryWrapper<PaymentOrder> reuseWrapper = new LambdaQueryWrapper<>();
            reuseWrapper.eq(PaymentOrder::getOrderId, orderIdValue)
                .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_PENDING);
            PaymentOrder reused = paymentOrderService.getOne(reuseWrapper);
            if (reused == null) {
                // 极端窗口：并发单已存在却查不到（已被回调改状态）。改造前这里会返回一个未落库的
                // 游离支付单对象（前端拿到也无法支付），改为明确失败并留痕，由用户重试。
                log.error("[支付] 唯一索引拦截后未查到可复用的待支付单: orderId={}", orderId);
                return null;
            }
            paymentOrder = reused;
            createdNow = false;
        }

        // 渠道预下单：事务外调用（真实渠道为外部 HTTP，避免长事务）
        String prepayParams;
        try {
            prepayParams = channel.createPayment(orderId, paymentOrder.getPayNo(), order.getAmount());
        } catch (Exception e) {
            log.error("[支付] 渠道预下单失败: orderId={}, channel={}", orderId, channel.channelCode(), e);
            if (createdNow) {
                // 刚建的 PENDING 单没有存在意义，且 uk_order_id 会挡住该订单后续支付，必须清掉
                paymentOrderMapper.deleteById(paymentOrder.getId());
            }
            return null;
        }
        paymentOrder.setPrepayParams(prepayParams);
        PaymentOrder writeBack = new PaymentOrder();
        writeBack.setId(paymentOrder.getId());
        writeBack.setPrepayParams(prepayParams);
        writeBack.setUpdateTime(LocalDateTime.now());
        paymentOrderMapper.updateById(writeBack);

        // 模拟渠道：服务端直接完成支付，保持"支付即完成"语义（真实渠道由回调驱动）。
        // handleCallback 是同类自调用，注解事务不会经过代理，这里显式用短事务包它的多步本地写。
        if (PaymentOrder.CHANNEL_MOCK.equals(paymentOrder.getPayChannel())) {
            Map<String, String> mockCallback = new HashMap<>();
            mockCallback.put("payNo", paymentOrder.getPayNo());
            mockCallback.put("tradeNo", "MOCK" + System.currentTimeMillis());
            mockCallback.put("amount", paymentOrder.getAmount() == null ? null : paymentOrder.getAmount().toPlainString());
            boolean paid = txTemplate().execute(status -> handleCallback(PaymentOrder.CHANNEL_MOCK, mockCallback));
            if (Boolean.TRUE.equals(paid)) {
                PaymentOrder paidOrder = queryPayment(orderId);
                if (paidOrder != null) {
                    return paidOrder;
                }
            }
        }
        log.info("[支付] 创建支付单成功: orderId={}, payNo={}, channel={}, amount={}",
            orderId, paymentOrder.getPayNo(), channel.channelCode(), order.getAmount());
        return paymentOrder;
    }

    /**
     * 构造待支付支付单（未落库）。
     *
     * @param orderIdValue 订单ID（雪花 Long）
     * @param order        订单（取金额）
     * @param channel      支付渠道
     * @return 状态 PENDING 的支付单
     */
    private PaymentOrder newPendingPaymentOrder(Long orderIdValue, Order order, PayChannel channel) {
        String payNo = idGenerator.nextId(new PaymentOrder()).toString();
        PaymentOrder paymentOrder = new PaymentOrder();
        paymentOrder.setId(idGenerator.nextId(new PaymentOrder()).toString());
        paymentOrder.setOrderId(orderIdValue);
        paymentOrder.setPayNo(payNo);
        paymentOrder.setPayChannel(channel.channelCode());
        paymentOrder.setAmount(order.getAmount());
        paymentOrder.setStatus(PaymentOrder.STATUS_PENDING);
        paymentOrder.setCreateTime(LocalDateTime.now());
        paymentOrder.setUpdateTime(LocalDateTime.now());
        return paymentOrder;
    }

    /**
     * 处理支付回调（验签通过后置支付单为已支付，并联动更新订单支付状态）
     *
     * @param channel 渠道编码
     * @param params  回调参数
     * @return 是否处理成功
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean handleCallback(String channelCode, Map<String, String> params) {
        PayChannel channel = resolveChannel(channelCode);
        if (channel == null) {
            log.warn("[支付] 未知支付渠道: {}", channelCode);
            return false;
        }
        // 验签
        if (!channel.verifyCallback(params)) {
            log.warn("[支付] 回调验签失败: channel={}", channelCode);
            return false;
        }
        String payNo = channel.parseTradeNo(params);
        if (StringUtils.isBlank(payNo)) {
            log.warn("[支付] 回调缺少支付流水号: channel={}", channelCode);
            return false;
        }
        // 外部渠道（微信/支付宝）服务器回调无登录态、网关注入不了 tenantId 头，多租户插件会给
        // 支付单/订单的查询与更新追加 tenant_id=0，回调必然落空。这里按全局唯一的 pay_no 反查
        // 真实租户并临时建立系统态上下文（与 itxinfei-logistics-netty MQ 消费端同模式），finally 清理防线程复用串租户。
        // mock 渠道的回调发生在创建支付单的 HTTP 线程内（请求头已带租户），不会进入该分支。
        boolean systemContext = false;
        if (currentTenantAbsent()) {
            Long callbackTenantId = paymentOrderMapper.selectTenantIdByPayNo(payNo);
            if (callbackTenantId != null) {
                TenantContextHolder.setTenantId(callbackTenantId);
                systemContext = true;
            }
        }
        try {
            LambdaQueryWrapper<PaymentOrder> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(PaymentOrder::getPayNo, payNo);
            PaymentOrder paymentOrder = paymentOrderService.getOne(wrapper);
            if (paymentOrder == null) {
                log.warn("[支付] 回调对应支付单不存在: payNo={}", payNo);
                return false;
            }
            // 渠道一致性校验：回调渠道必须与支付单创建渠道一致，防止跨渠道伪造
            if (!paymentOrder.getPayChannel().equals(channelCode)) {
                log.warn("[支付] 回调渠道与支付单不一致: payNo={}, 支付单渠道={}, 回调渠道={}",
                    payNo, paymentOrder.getPayChannel(), channelCode);
                return false;
            }
            // 金额一致性校验：回调金额与支付单金额一致才确认支付，防止篡改金额
            if (params.get("amount") != null) {
                try {
                    BigDecimal callbackAmount = new BigDecimal(params.get("amount"));
                    if (paymentOrder.getAmount() != null
                            && callbackAmount.compareTo(paymentOrder.getAmount()) != 0) {
                        log.warn("[支付] 回调金额与支付单不一致: payNo={}, 支付单金额={}, 回调金额={}",
                            payNo, paymentOrder.getAmount(), callbackAmount);
                        return false;
                    }
                } catch (NumberFormatException e) {
                    log.warn("[支付] 回调金额格式非法: payNo={}, amount={}", payNo, params.get("amount"));
                    return false;
                }
            }
            if (PaymentOrder.STATUS_PAID == paymentOrder.getStatus()) {
                log.info("[支付] 支付单已处理，跳过重复回调: payNo={}", payNo);
                return true;
            }

            // 置支付单为已支付：带旧状态条件，防与退款/重复回调并发互相覆盖（P1-#19）
            boolean paid = paymentOrderService.lambdaUpdate()
                    .eq(PaymentOrder::getId, paymentOrder.getId())
                    .ne(PaymentOrder::getStatus, PaymentOrder.STATUS_PAID)
                    .set(PaymentOrder::getStatus, PaymentOrder.STATUS_PAID)
                    .set(PaymentOrder::getChannelTradeNo, params.get("tradeNo"))
                    .set(PaymentOrder::getPayTime, LocalDateTime.now())
                    .set(PaymentOrder::getUpdateTime, LocalDateTime.now())
                    .update();
            if (!paid) {
                // 读到的不是已支付、写时已变：说明并发回调已处理过，按幂等成功返回，不再联动订单
                log.info("[支付] 支付单已被并发回调处理，跳过: payNo={}", payNo);
                return true;
            }

            // 联动订单支付状态
            Order orderUpdate = new Order();
            orderUpdate.setId(paymentOrder.getOrderId());
            orderUpdate.setPaymentStatus(OrderPaymentStatus.PAID.getStatus());
            orderService.updateById(orderUpdate);

            log.info("[支付] 支付回调处理成功: payNo={}, orderId={}", payNo, paymentOrder.getOrderId());
            return true;
        } finally {
            if (systemContext) {
                TenantContextHolder.clear();
            }
        }
    }

    /**
     * 判断当前线程是否缺少有效租户上下文。
     *
     * <p>判定口径与 itxinfei-logistics-oms 的 TenantLineHandler 保持一致：HTTP 请求头 tenantId（网关注入）
     * 优先，其次系统态 {@link TenantContextHolder}，两级都缺失时由外部回调反查租户补上下文。</p>
     */
    private boolean currentTenantAbsent() {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            String headerTenantId = attributes.getRequest().getHeader("tenantId");
            if (StringUtils.isNotBlank(headerTenantId)) {
                try {
                    Long.parseLong(headerTenantId.trim());
                    return false;
                } catch (NumberFormatException ignored) {
                    // 非法头值与插件侧行为一致：落到系统态上下文判断
                }
            }
        }
        return TenantContextHolder.getTenantId() == null;
    }

    /**
     * 查询支付状态
     *
     * @param orderId 订单ID
     * @return 支付单
     */
    @Override
    public PaymentOrder queryPayment(String orderId) {
        Long orderIdValue = IdConverter.toLong(orderId);
        if (orderIdValue == null) {
            return null;
        }
        LambdaQueryWrapper<PaymentOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(PaymentOrder::getOrderId, orderIdValue);
        return paymentOrderService.getOne(wrapper);
    }

    /**
     * 退款
     *
     * @param orderId 订单ID
     * @return 是否成功
     */
    /**
     * 退款。
     *
     * <p>并发口径：先用「已支付 → 退款中」的条件更新抢占退款权，影响行数为 0 即说明已被其他请求处理，
     * 直接拒绝；抢到后再调渠道。渠道调用刻意放在事务外——既避免外部 HTTP 把数据库连接/事务拖长，
     * 也避免"渠道已退成功但本地事务回滚"的错账。渠道失败则把占位回滚为已支付，允许重试。</p>
     */
    @Override
    public boolean refund(String orderId) {
        PaymentOrder paymentOrder = queryPayment(orderId);
        if (paymentOrder == null) {
            log.warn("[支付] 退款失败：无支付单: orderId={}", orderId);
            return false;
        }
        if (PaymentOrder.STATUS_PAID != paymentOrder.getStatus()) {
            log.warn("[支付] 退款失败：支付单未支付或已处理: orderId={}, status={}", orderId, paymentOrder.getStatus());
            return false;
        }
        PayChannel channel = resolveChannel(paymentOrder.getPayChannel());
        if (channel == null) {
            log.error("[支付] 退款失败：未找到渠道实现: orderId={}, channel={}", orderId, paymentOrder.getPayChannel());
            return false;
        }

        // 抢占退款权：PAID -> REFUNDING（条件更新，原子）
        PaymentOrder claiming = new PaymentOrder();
        claiming.setId(paymentOrder.getId());
        claiming.setStatus(PaymentOrder.STATUS_REFUNDING);
        claiming.setUpdateTime(LocalDateTime.now());
        LambdaUpdateWrapper<PaymentOrder> claimWrapper = new LambdaUpdateWrapper<>();
        claimWrapper.eq(PaymentOrder::getId, paymentOrder.getId())
                .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_PAID);
        if (paymentOrderMapper.update(claiming, claimWrapper) <= 0) {
            log.warn("[支付] 退款失败：支付单已被并发处理，拒绝重复退款: orderId={}, payNo={}",
                    orderId, paymentOrder.getPayNo());
            return false;
        }

        boolean success = false;
        try {
            success = channel.refund(orderId, paymentOrder.getPayNo(), paymentOrder.getAmount());
        } catch (Exception e) {
            log.error("[支付] 渠道退款调用异常: orderId={}, channel={}", orderId, paymentOrder.getPayChannel(), e);
        }

        if (success) {
            PaymentOrder done = new PaymentOrder();
            done.setId(paymentOrder.getId());
            done.setStatus(PaymentOrder.STATUS_REFUNDED);
            done.setUpdateTime(LocalDateTime.now());
            LambdaUpdateWrapper<PaymentOrder> doneWrapper = new LambdaUpdateWrapper<>();
            doneWrapper.eq(PaymentOrder::getId, paymentOrder.getId())
                    .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_REFUNDING);
            // 本地两写同事务：支付单置已退款 + 订单联动已退款。
            // 渠道调用已在其上方完成且刻意在事务外，这里只包纯本地写，消除"支付单已退、订单未同步"的半更新窗口。
            Boolean localDone = txTemplate().execute(status -> {
                int rows = paymentOrderMapper.update(done, doneWrapper);
                if (rows <= 0) {
                    // 退款中状态被并发改动：回滚本次本地写，由下方日志转人工对账
                    status.setRollbackOnly();
                    return Boolean.FALSE;
                }
                // 联动订单支付状态为已退款，保持订单与支付单生命周期一致
                Order orderUpdate = new Order();
                orderUpdate.setId(paymentOrder.getOrderId());
                orderUpdate.setPaymentStatus(OrderPaymentStatus.REFUNDED.getStatus());
                orderService.updateById(orderUpdate);
                return Boolean.TRUE;
            });
            if (!Boolean.TRUE.equals(localDone)) {
                log.error("[支付] 渠道已退款但本地状态置为已退款失败（退款中状态被并发改动），需人工对账: orderId={}, payNo={}",
                        orderId, paymentOrder.getPayNo());
                return false;
            }

            log.info("[支付] 退款成功: orderId={}, payNo={}", orderId, paymentOrder.getPayNo());
            return true;
        }

        // 渠道失败：释放占位回到已支付，允许后续重试
        PaymentOrder revert = new PaymentOrder();
        revert.setId(paymentOrder.getId());
        revert.setStatus(PaymentOrder.STATUS_PAID);
        revert.setUpdateTime(LocalDateTime.now());
        LambdaUpdateWrapper<PaymentOrder> revertWrapper = new LambdaUpdateWrapper<>();
        revertWrapper.eq(PaymentOrder::getId, paymentOrder.getId())
                .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_REFUNDING);
        if (paymentOrderMapper.update(revert, revertWrapper) <= 0) {
            log.error("[支付] 渠道退款失败且占位回滚失败，支付单停留在退款中，需人工处理: orderId={}, payNo={}",
                    orderId, paymentOrder.getPayNo());
        } else {
            log.error("[支付] 渠道退款失败，已回滚为已支付: orderId={}, channel={}", orderId, paymentOrder.getPayChannel());
        }
        return false;
    }

    /**
     * 登记线下退款完成（PAY-03 登记态，《137》§七）——**不调用任何支付渠道 API**。
     *
     * <p>与 {@link #refund(String)} 的差别：本方法只做本地两写（支付单置已退款 + 订单联动已退款），
     * 且收进同一个短事务，消除「支付单已退、订单未同步」的半更新窗口。用于真实通道挂起期间
     * （D-65 + Q-X46）的线下退款登记，界面与文档一律表述为「线下退款已登记」，不得写成资金已退回。</p>
     *
     * <p>并发口径：仅当支付单当前为「已支付」才置为「已退款」（条件更新 CAS），影响行数 0 即拒绝，
     * 避免与渠道退款链（{@link #refund(String)}）或另一笔登记互相覆盖。</p>
     */
    @Override
    public boolean recordOfflineRefund(PaymentOrder paymentOrder, BigDecimal actualAmount, Long operator) {
        if (paymentOrder == null || paymentOrder.getId() == null || paymentOrder.getOrderId() == null) {
            log.warn("[支付] 线下退款登记失败：支付单参数不全");
            return false;
        }

        PaymentOrder done = new PaymentOrder();
        done.setId(paymentOrder.getId());
        done.setStatus(PaymentOrder.STATUS_REFUNDED);
        done.setUpdateTime(LocalDateTime.now());
        LambdaUpdateWrapper<PaymentOrder> doneWrapper = new LambdaUpdateWrapper<>();
        doneWrapper.eq(PaymentOrder::getId, paymentOrder.getId())
                .eq(PaymentOrder::getStatus, PaymentOrder.STATUS_PAID);

        Boolean localDone = txTemplate().execute(status -> {
            int rows = paymentOrderMapper.update(done, doneWrapper);
            if (rows <= 0) {
                // 支付单已非「已支付」（被渠道退款链或并发登记处理）：回滚本次本地写
                status.setRollbackOnly();
                return Boolean.FALSE;
            }
            // 联动订单支付状态：仅当订单当前仍为「已支付」才置已退款，避免覆盖其它支付状态
            Order orderUpdate = new Order();
            orderUpdate.setId(paymentOrder.getOrderId());
            orderUpdate.setPaymentStatus(OrderPaymentStatus.REFUNDED.getStatus());
            LambdaUpdateWrapper<Order> orderWrapper = new LambdaUpdateWrapper<>();
            orderWrapper.eq(Order::getId, paymentOrder.getOrderId())
                    .eq(Order::getPaymentStatus, OrderPaymentStatus.PAID.getStatus());
            orderService.update(orderUpdate, orderWrapper);
            return Boolean.TRUE;
        });

        if (!Boolean.TRUE.equals(localDone)) {
            log.warn("[支付] 线下退款登记失败：支付单非已支付或已被并发改动，需人工核对: payId={}, orderId={}",
                    paymentOrder.getId(), paymentOrder.getOrderId());
            return false;
        }
        log.info("[支付] 线下退款登记成功（登记态，未调用渠道）: payId={}, orderId={}, actualAmount={}, operator={}",
                paymentOrder.getId(), paymentOrder.getOrderId(), actualAmount, operator);
        return true;
    }

    /**
     * 按渠道编码解析渠道实现
     *
     * @param channelCode 渠道编码
     * @return 渠道实现；未知返回 null
     */
    private PayChannel resolveChannel(String channelCode) {
        if (payChannels != null) {
            for (PayChannel channel : payChannels) {
                if (channel.channelCode().equals(channelCode)) {
                    return channel;
                }
            }
        }
        return null;
    }
}
