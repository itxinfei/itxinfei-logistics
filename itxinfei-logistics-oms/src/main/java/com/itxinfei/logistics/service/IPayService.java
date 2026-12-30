package com.itxinfei.logistics.service;

import com.itxinfei.logistics.entity.PaymentOrder;

import java.util.Map;

/**
 * 统一支付服务
 *
 * <p>对外提供支付创建、回调处理、查询与退款能力，
 * 内部根据配置选择微信/支付宝/模拟渠道，并维护支付单状态与订单支付状态联动。</p>
 */
public interface IPayService {

    /**
     * 创建支付（生成支付单并预下单）
     *
     * @param orderId 订单ID
     * @return 支付单（含 prepayParams）
     */
    PaymentOrder createPayment(String orderId);

    /**
     * 处理支付回调（验签通过后置支付单为已支付，并联动更新订单支付状态）
     *
     * @param channel 渠道编码
     * @param params  回调参数
     * @return 是否处理成功
     */
    boolean handleCallback(String channel, Map<String, String> params);

    /**
     * 查询支付状态
     *
     * @param orderId 订单ID
     * @return 支付单
     */
    PaymentOrder queryPayment(String orderId);

    /**
     * 退款
     *
     * @param orderId 订单ID
     * @return 是否成功
     */
    boolean refund(String orderId);

    /**
     * 登记线下退款完成（PAY-03 登记态，《137》§七）。
     *
     * <p>与 {@link #refund(String)} 的本质区别：<b>不调用任何支付渠道 API</b>，
     * 只在本地把「支付单置已退款 + 订单联动已退款」放进同一个短事务。
     * 用于真实通道挂起期间（D-65 + Q-X46）的线下退款登记，不构成资金闭环。</p>
     *
     * <p>并发口径：仅当支付单当前为「已支付」才允许置为「已退款」（条件更新 CAS）；
     * 影响行数为 0 说明已被并发处理或状态不符，返回 false，由调用方提示刷新重试。</p>
     *
     * @param paymentOrder 支付单（必须是当前持久化对象）
     * @param actualAmount 实际线下退款金额（仅作日志留痕，不参与本地状态判定）
     * @param operator     操作人（可空）
     * @return true=本地登记成功；false=支付单状态不是已支付或写入失败
     */
    boolean recordOfflineRefund(PaymentOrder paymentOrder, java.math.BigDecimal actualAmount, Long operator);
}
