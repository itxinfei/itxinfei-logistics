package com.itxinfei.logistics.pay;

import com.alibaba.fastjson2.JSON;
import com.github.binarywang.wxpay.bean.notify.SignatureHeader;
import com.github.binarywang.wxpay.bean.notify.WxPayNotifyV3Result;
import com.github.binarywang.wxpay.bean.request.WxPayOrderQueryV3Request;
import com.github.binarywang.wxpay.bean.request.WxPayRefundV3Request;
import com.github.binarywang.wxpay.bean.request.WxPayUnifiedOrderV3Request;
import com.github.binarywang.wxpay.bean.result.WxPayOrderQueryV3Result;
import com.github.binarywang.wxpay.bean.result.WxPayRefundV3Result;
import com.github.binarywang.wxpay.bean.result.WxPayUnifiedOrderV3Result;
import com.github.binarywang.wxpay.bean.result.enums.TradeTypeEnum;
import com.github.binarywang.wxpay.config.WxPayConfig;
import com.github.binarywang.wxpay.service.WxPayService;
import com.github.binarywang.wxpay.service.impl.WxPayServiceImpl;
import com.itxinfei.logistics.entity.PaymentOrder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * 微信支付渠道适配（WxJava 4.8.0 对接 APIv3）
 *
 * <p>2026-12-23 由自写 RestTemplate + 自研签名改为 WxJava 官方 SDK，一次解决三件事：
 * 平台证书自动下载与轮换（原实现用配置里的静态公钥，微信轮换证书后验签全废）、
 * 回调 AES-GCM 解密与验签、查单/关单。</p>
 *
 * <p>按版本基线 §8 不引 wx-java-pay-spring-boot-starter（它绑 Spring Boot 2/3 自动配置），
 * 改为这里手动构建 {@link WxPayService}，懒加载以便未配置商户参数时不影响启动。</p>
 *
 * <p>下单走 NATIVE 扫码：{@link PayChannel#createPayment} 签名只有 orderId/payNo/amount，
 * 没有 JSAPI 必需的 payer.openid；待接口补 openid 后再切 TradeTypeEnum.JSAPI。</p>
 */
@Slf4j
@Component
public class WechatPayChannel implements PayChannel {

    /** 微信支付 AppID（小程序/公众号） */
    @Value("${pay.wechat.app-id:}")
    private String appId;

    /** 微信支付商户号 */
    @Value("${pay.wechat.mch-id:}")
    private String mchId;

    /** APIv3 密钥（商户平台设置，32 位；回调 resource 解密用） */
    @Value("${pay.wechat.api-key:}")
    private String apiV3Key;

    /** 商户 API 证书私钥（PKCS8 PEM，去掉头尾） */
    @Value("${pay.wechat.merchant-private-key:}")
    private String merchantPrivateKey;

    /** 商户证书序列号 */
    @Value("${pay.wechat.merchant-serial-no:}")
    private String merchantSerialNo;

    /** 支付回调通知地址 */
    @Value("${pay.wechat.notify-url:}")
    private String notifyUrl;

    /** 平台证书缓存目录（可选；配了则把微信平台证书落盘复用，不配则由 SDK 内存态下载） */
    @Value("${pay.wechat.cert-path:}")
    private String certPath;

    private volatile WxPayService wxPayService;

    @Override
    public String channelCode() {
        return PaymentOrder.CHANNEL_WECHAT;
    }

    @Override
    public String createPayment(String orderId, String payNo, BigDecimal amount) {
        // 未配置商户参数时降级为模拟预支付参数，保证开发/演示环境可联调
        if (!isConfigured()) {
            log.warn("[微信支付] 未配置商户参数，返回模拟预支付参数: payNo={}", payNo);
            return mockParams(orderId, payNo, amount);
        }
        try {
            WxPayUnifiedOrderV3Request request = new WxPayUnifiedOrderV3Request();
            request.setOutTradeNo(payNo);
            request.setDescription("心飞物流-订单" + orderId);
            if (StringUtils.isNotBlank(notifyUrl)) {
                request.setNotifyUrl(notifyUrl);
            }
            WxPayUnifiedOrderV3Request.Amount amountObj = new WxPayUnifiedOrderV3Request.Amount();
            amountObj.setTotal(toCents(amount));
            amountObj.setCurrency("CNY");
            request.setAmount(amountObj);

            WxPayUnifiedOrderV3Result result = service().unifiedOrderV3(TradeTypeEnum.NATIVE, request);
            Map<String, Object> prepay = new HashMap<>();
            prepay.put("payNo", payNo);
            prepay.put("channel", channelCode());
            prepay.put("codeUrl", result.getCodeUrl());
            prepay.put("prepayId", result.getPrepayId());
            log.info("[微信支付] NATIVE 下单成功: payNo={}", payNo);
            return JSON.toJSONString(prepay);
        } catch (Exception e) {
            // 配置齐全却下单失败（私钥错/商户号错/网络）必须上抛：若这里返回模拟参数，
            // 用户会拿到一个看起来能付的假支付串，钱实际一分没动。
            log.error("[微信支付] 统一下单失败: payNo={}", payNo, e);
            throw new IllegalStateException("微信支付下单失败: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean verifyCallback(Map<String, String> params) {
        if (!isConfigured()) {
            log.warn("[微信支付] 未配置商户参数，拒绝回调验签（fail-closed）");
            return false;
        }
        String rawBody = params.get("rawBody");
        if (StringUtils.isBlank(rawBody)) {
            log.warn("[微信支付] 回调缺少原文报文，无法验签，拒绝");
            return false;
        }
        try {
            SignatureHeader header = SignatureHeader.builder()
                    .signature(params.get("wechatpay_signature"))
                    .timeStamp(params.get("wechatpay_timestamp"))
                    .nonce(params.get("wechatpay_nonce"))
                    .serial(params.get("wechatpay_serial"))
                    .build();
            // SDK 内部完成：平台证书验签 + AES-GCM 解密 resource（证书轮换由 SDK 处理）
            WxPayNotifyV3Result notify = service().parseOrderNotifyV3Result(rawBody, header);
            if (notify == null || notify.getResult() == null) {
                return false;
            }
            WxPayNotifyV3Result.DecryptNotifyResult result = notify.getResult();
            // 微信平台证书是全体商户共用的一套，验签通过只证明「报文来自微信」，
            // 不证明「这单是发给我的」。必须再核对 appid/mchid，否则别的商户的通知转投过来同样能过验签。
            if (!appId.equals(result.getAppid()) || !mchId.equals(result.getMchid())) {
                log.warn("[微信支付] 回调 appid/mchid 与本商户不符，拒绝: appid={}, mchid={}",
                        result.getAppid(), result.getMchid());
                return false;
            }
            if (!"SUCCESS".equals(result.getTradeState())) {
                log.warn("[微信支付] 回调交易状态非成功: payNo={}, state={}",
                        result.getOutTradeNo(), result.getTradeState());
                return false;
            }
            // 回填给上层：上层按 out_trade_no 找单、按 amount 做金额一致性校验
            params.put("out_trade_no", result.getOutTradeNo());
            params.put("tradeNo", result.getTransactionId());
            if (result.getAmount() != null && result.getAmount().getTotal() != null) {
                // 微信金额单位是分，上层按元比较，这里转成元的字符串再放回去
                params.put("amount", BigDecimal.valueOf(result.getAmount().getTotal())
                        .movePointLeft(2).toPlainString());
            }
            return true;
        } catch (Exception e) {
            log.warn("[微信支付] 回调验签/解密失败: {}", e.getMessage());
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
            WxPayOrderQueryV3Request request = new WxPayOrderQueryV3Request();
            request.setOutTradeNo(payNo);
            WxPayOrderQueryV3Result result = service().queryOrderV3(request);
            boolean paid = result != null && "SUCCESS".equals(result.getTradeState());
            log.info("[微信支付] 查单结果: payNo={}, state={}, paid={}",
                    payNo, result == null ? null : result.getTradeState(), paid);
            return paid;
        } catch (Exception e) {
            log.warn("[微信支付] 查单失败: payNo={}, {}", payNo, e.getMessage());
            return false;
        }
    }

    @Override
    public boolean refund(String orderId, String payNo, BigDecimal amount) {
        if (!isConfigured()) {
            // 未配置时绝不能返回 true：上层会把支付单与订单写成 REFUNDED，凭空造一笔已退的账
            log.warn("[微信支付] 未配置商户参数，退款未发起: payNo={}", payNo);
            return false;
        }
        try {
            WxPayRefundV3Request request = new WxPayRefundV3Request();
            request.setOutTradeNo(payNo);
            // 退款单号带时间戳：原实现固定 "R"+payNo，同一单第二次退款会撞 out_refund_no 唯一约束
            request.setOutRefundNo("RF" + payNo + System.currentTimeMillis());
            WxPayRefundV3Request.Amount amountObj = new WxPayRefundV3Request.Amount();
            int cents = toCents(amount);
            amountObj.setRefund(cents);
            amountObj.setTotal(cents);
            amountObj.setCurrency("CNY");
            request.setAmount(amountObj);
            request.setReason("心飞物流退款");

            WxPayRefundV3Result result = service().refundV3(request);
            boolean success = result != null && "SUCCESS".equals(result.getStatus());
            if (success) {
                log.info("[微信支付] 退款成功: payNo={}, refundId={}", payNo, result.getRefundId());
            } else {
                log.warn("[微信支付] 退款未成功: payNo={}, status={}",
                        payNo, result == null ? null : result.getStatus());
            }
            return success;
        } catch (Exception e) {
            log.error("[微信支付] 退款失败: payNo={}", payNo, e);
            return false;
        }
    }

    /**
     * 元 → 分。微信金额单位是分，用 BigDecimal 精确进位，禁止 double 转换
     */
    private int toCents(BigDecimal amount) {
        return amount.movePointRight(2).intValueExact();
    }

    /**
     * 商户参数是否配置齐全（平台证书不在此列：由 SDK 用商户私钥自动下载）
     */
    @Override
    public boolean isConfigured() {
        return StringUtils.isNotBlank(appId)
                && StringUtils.isNotBlank(mchId)
                && StringUtils.isNotBlank(apiV3Key)
                && StringUtils.isNotBlank(merchantPrivateKey)
                && StringUtils.isNotBlank(merchantSerialNo);
    }

    /**
     * 懒加载 WxPayService：未配置时不构建，避免开发环境无参数启动失败
     */
    private WxPayService service() {
        if (wxPayService == null) {
            synchronized (this) {
                if (wxPayService == null) {
                    WxPayConfig config = new WxPayConfig();
                    config.setAppId(appId);
                    config.setMchId(mchId);
                    config.setApiV3Key(apiV3Key);
                    config.setPrivateKeyString(merchantPrivateKey);
                    config.setCertSerialNo(merchantSerialNo);
                    if (StringUtils.isNotBlank(certPath)) {
                        config.setKeyPath(certPath);
                    }
                    WxPayService service = new WxPayServiceImpl();
                    service.setConfig(config);
                    wxPayService = service;
                    log.info("[微信支付] WxPayService 已初始化: mchId={}, appId={}", mchId, appId);
                }
            }
        }
        return wxPayService;
    }

    /**
     * 模拟预支付参数（开发/演示环境）
     */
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
