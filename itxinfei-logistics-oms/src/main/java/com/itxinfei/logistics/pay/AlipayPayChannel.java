package com.itxinfei.logistics.pay;

import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradePagePayResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.entity.PaymentOrder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * 支付宝渠道适配（alipay-sdk-java 4.40 对接开放平台）
 *
 * <p>2026-12-23 由自写签名 + 拼表单改为官方 SDK，修掉原实现两处硬缺口：
 * 退款只签名不投递（原代码注释自承「退款请求尚未真正投递」）、查单直接返回 false。</p>
 *
 * <p>下单用 <code>alipay.trade.page.pay</code> 页面支付，SDK 生成可直接提交的表单 HTML，
 * 前端拿到 formHtml 后写入页面即跳转支付宝收银台。</p>
 */
@Slf4j
@Component
public class AlipayPayChannel implements PayChannel {

    /** 支付宝开放平台 AppId */
    @Value("${pay.alipay.app-id:}")
    private String appId;

    /** 应用私钥（RSA2，PKCS8 PEM，去头尾） */
    @Value("${pay.alipay.private-key:}")
    private String privateKey;

    /** 支付宝公钥（用于异步通知验签） */
    @Value("${pay.alipay.public-key:}")
    private String publicKey;

    /** 支付宝网关地址 */
    @Value("${pay.alipay.gateway:https://openapi.alipay.com/gateway.do}")
    private String gateway;

    /** 支付成功同步跳转地址 */
    @Value("${pay.alipay.return-url:}")
    private String returnUrl;

    /** 异步通知地址 */
    @Value("${pay.alipay.notify-url:}")
    private String notifyUrl;

    private volatile AlipayClient alipayClient;

    @Override
    public String channelCode() {
        return PaymentOrder.CHANNEL_ALIPAY;
    }

    @Override
    public String createPayment(String orderId, String payNo, BigDecimal amount) {
        if (!isConfigured()) {
            log.warn("[支付宝] 未配置商户参数，返回模拟预支付参数: payNo={}", payNo);
            return mockParams(orderId, payNo, amount);
        }
        try {
            AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
            if (StringUtils.isNotBlank(returnUrl)) {
                request.setReturnUrl(returnUrl);
            }
            if (StringUtils.isNotBlank(notifyUrl)) {
                request.setNotifyUrl(notifyUrl);
            }
            AlipayTradePagePayModel model = new AlipayTradePagePayModel();
            model.setOutTradeNo(payNo);
            model.setProductCode("FAST_INSTANT_TRADE_PAY");
            model.setTotalAmount(amount.toPlainString());
            model.setSubject("心飞物流-订单" + orderId);
            request.setBizModel(model);

            AlipayTradePagePayResponse response = client().pageExecute(request);
            Map<String, Object> payload = new HashMap<>();
            payload.put("payNo", payNo);
            payload.put("channel", channelCode());
            // SDK 生成的表单 HTML，前端 document.write 后自动提交到支付宝收银台
            payload.put("formHtml", response == null ? null : response.getBody());
            log.info("[支付宝] 页面支付表单已生成: payNo={}, amount={}", payNo, amount);
            return JSON.toJSONString(payload);
        } catch (Exception e) {
            // 配置齐全却下单失败（私钥错/AppId 错/网络）必须上抛：返回模拟参数等于把失败伪装成可支付
            log.error("[支付宝] 下单失败: payNo={}", payNo, e);
            throw new IllegalStateException("支付宝下单失败: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean verifyCallback(Map<String, String> params) {
        // 未配置商户参数时不接受回调（fail-closed），避免无验签状态下伪造支付
        if (!isConfigured()) {
            log.warn("[支付宝] 未配置商户参数，拒绝回调验签");
            return false;
        }
        if (params == null || params.get("out_trade_no") == null) {
            return false;
        }
        try {
            // 过滤 null 值：回调 map 里塞 null 会让 SDK 验签抛异常
            Map<String, String> checkParams = new HashMap<>();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (entry.getValue() != null) {
                    checkParams.put(entry.getKey(), entry.getValue());
                }
            }
            // AlipaySignature 内部会剔除 sign / sign_type 后按字母序拼接验签
            boolean verified = AlipaySignature.rsaCheckV1(checkParams, publicKey, "utf-8", "RSA2");
            if (!verified) {
                log.warn("[支付宝] 异步通知验签失败: payNo={}", params.get("out_trade_no"));
                return false;
            }
            // 交易状态校验：仅 TRADE_SUCCESS / TRADE_FINISHED 视为支付成功
            // 先核对 app_id：验签只能证明报文来自支付宝，不能证明是发给本应用的
            String notifyAppId = params.get("app_id");
            if (StringUtils.isNotBlank(notifyAppId) && !appId.equals(notifyAppId)) {
                log.warn("[支付宝] 通知 app_id 与本应用不符，拒绝: {}", notifyAppId);
                return false;
            }
            String tradeStatus = params.get("trade_status");
            return "TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus);
        } catch (Exception e) {
            log.warn("[支付宝] 回调验签异常: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public String parseTradeNo(Map<String, String> params) {
        return params == null ? null : params.get("out_trade_no");
    }

    @Override
    public boolean queryPayment(String orderId, String payNo) {
        if (!isConfigured()) {
            return false;
        }
        try {
            AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
            AlipayTradeQueryModel model = new AlipayTradeQueryModel();
            model.setOutTradeNo(payNo);
            request.setBizModel(model);
            AlipayTradeQueryResponse response = client().execute(request);
            boolean paid = response != null && response.isSuccess()
                    && ("TRADE_SUCCESS".equals(response.getTradeStatus())
                        || "TRADE_FINISHED".equals(response.getTradeStatus()));
            log.info("[支付宝] 查单结果: payNo={}, tradeStatus={}, paid={}",
                    payNo, response == null ? null : response.getTradeStatus(), paid);
            return paid;
        } catch (Exception e) {
            log.warn("[支付宝] 查单失败: payNo={}, {}", payNo, e.getMessage());
            return false;
        }
    }

    @Override
    public boolean refund(String orderId, String payNo, BigDecimal amount) {
        if (!isConfigured()) {
            // 未配置时返回 true 会让上层把支付单与订单写成 REFUNDED——账上显示已退，客户一分没收到
            log.warn("[支付宝] 未配置商户参数，退款未发起: payNo={}", payNo);
            return false;
        }
        try {
            AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
            AlipayTradeRefundModel model = new AlipayTradeRefundModel();
            model.setOutTradeNo(payNo);
            model.setRefundAmount(amount.toPlainString());
            // 退款请求号带时间戳：区分同一单的多次退款
            model.setOutRequestNo("RF" + payNo + System.currentTimeMillis());
            request.setBizModel(model);

            AlipayTradeRefundResponse response = client().execute(request);
            boolean success = response != null && response.isSuccess();
            if (success) {
                log.info("[支付宝] 退款成功: payNo={}, amount={}", payNo, amount);
            } else {
                // 原实现是「签完名就 return false」，等于支付宝退款 100% 失败；现在真投递并按网关响应判定
                log.warn("[支付宝] 退款未成功: payNo={}, code={}, msg={}",
                        payNo, response == null ? null : response.getCode(),
                        response == null ? null : response.getMsg());
            }
            return success;
        } catch (Exception e) {
            log.error("[支付宝] 退款失败: payNo={}", payNo, e);
            return false;
        }
    }

    @Override
    public boolean isConfigured() {
        return StringUtils.isNotBlank(appId)
                && StringUtils.isNotBlank(privateKey)
                && StringUtils.isNotBlank(publicKey);
    }

    /**
     * 懒加载 AlipayClient：未配置时不构建
     */
    private AlipayClient client() {
        if (alipayClient == null) {
            synchronized (this) {
                if (alipayClient == null) {
                    alipayClient = new DefaultAlipayClient(
                            gateway, appId, privateKey, "json", "utf-8", publicKey, "RSA2");
                    log.info("[支付宝] AlipayClient 已初始化: appId={}, gateway={}", appId, gateway);
                }
            }
        }
        return alipayClient;
    }

    private String mockParams(String orderId, String payNo, BigDecimal amount) {
        Map<String, Object> mockParams = new HashMap<>();
        mockParams.put("orderId", orderId);
        mockParams.put("payNo", payNo);
        mockParams.put("amount", amount);
        mockParams.put("channel", channelCode());
        mockParams.put("mockPayUrl", "/mock-pay/confirm?payNo=" + payNo);
        return JSON.toJSONString(mockParams);
    }
}
