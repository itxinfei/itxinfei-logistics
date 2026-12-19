package com.itxinfei.logistics.common.pay;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;

/**
 * 支付闸门（C1 取件签收 / R1 dispatch 拉单）：全仓唯一口径。
 *
 * <p>业务口径 D1=C：散客预付、签约月结+授信、无 COD。按 R1-DEC-01 两个开关分开灰度、默认均 false：</p>
 * <ul>
 *   <li>{@link #ENABLED_KEY}（C1，PAY-004/PAY-005）：拦截状态推进——预付未付订单不得取件、签收、入自提点；</li>
 *   <li>{@link #DISPATCH_ENABLED_KEY}（R1，PAY-008）：拦截 dispatch 按 status=4/6 拉单建运输任务，
 *       两个开关需同步灰度打开，但代码与提交分开，禁止把 dispatch 过滤塞进 C1。</li>
 * </ul>
 *
 * <p>关闭时调用方不得改变任何既有行为。字段语义来自订单：付款方式 1=预结（预付）、2=到付；
 * 按无 COD 口径，2 对应签约月结，不依赖在线支付。支付状态 1=未支付、2=已支付、3=已退款。
 * 缺省（null）一律从严：付款方式缺省视为预付，支付状态缺省视为未付。</p>
 */
@Slf4j
public final class PayGate {

    /** 动态参数键：C1 支付闸门灰度开关（取件/签收），默认 false */
    public static final String ENABLED_KEY = "pay.gate.enabled";

    /** 动态参数键：R1 dispatch 拉单灰度开关（PAY-008），默认 false；与 C1 同步灰度但独立控制 */
    public static final String DISPATCH_ENABLED_KEY = "pay.gate.dispatch-enabled";

    /**
     * 动态参数键：超授信拦截灰度开关（PAY-004「超授信进 HOLD」），默认 false。
     * 独立于上两个开关，便于单独回退额度过滤而不影响预付未付拦截。
     */
    public static final String CREDIT_ENABLED_KEY = "pay.gate.credit-enabled";

    /**
     * 动态参数键：未配置额度客户的默认授信额度（元）。
     *
     * <p>口径 N2「授信 5 万 / 30 天」（已签字 locked）：月结客户没有显式额度配置时按此默认执行，
     * 不是「不限额」。库中无该键或值非法时回落 {@link #DEFAULT_CREDIT_AMOUNT}。</p>
     */
    public static final String CREDIT_DEFAULT_AMOUNT_KEY = "credit.default-amount";

    /** 动态参数键：默认账期（天），口径同 N2，缺省回落 {@link #DEFAULT_CREDIT_TERM_DAYS} */
    public static final String CREDIT_DEFAULT_TERM_DAYS_KEY = "credit.default-term-days";

    /** N2 默认授信额度（元）：5 万 */
    public static final BigDecimal DEFAULT_CREDIT_AMOUNT = new BigDecimal("50000");

    /** N2 默认账期（天）：30 天 */
    public static final int DEFAULT_CREDIT_TERM_DAYS = 30;

    /** 付款方式：1=预结（预付） */
    private static final int PAYMENT_METHOD_PREPAID = 1;

    /** 支付状态：2=已支付（对应 OrderPaymentStatus.PAID，common 不依赖 oms-domain，故在此镜像取值） */
    private static final int PAYMENT_STATUS_PAID = 2;

    private PayGate() {
    }

    /**
     * C1 闸门是否开启（取件 / 签收 / 入自提点，PAY-004/PAY-005）。
     * 动态参数服务缺失（单测/无库场景）或读取异常时按关闭处理，
     * 避免配置中心抖动反过来拦住全量调度与作业。
     */
    public static boolean isEnabled(DynamicConfigService dynamicConfigService) {
        return readBoolean(dynamicConfigService, ENABLED_KEY);
    }

    /**
     * R1 闸门是否开启（dispatch 按 status 拉单，PAY-008）。默认 false，关闭时调度候选与改造前一致。
     * 必须与 C1 同步灰度打开，但开关独立，便于单独回退 dispatch 过滤而不影响取件/签收。
     */
    public static boolean isDispatchEnabled(DynamicConfigService dynamicConfigService) {
        return readBoolean(dynamicConfigService, DISPATCH_ENABLED_KEY);
    }

    /**
     * 超授信拦截是否开启（PAY-004）。默认 false，关闭时不做任何额度过滤。
     *
     * <p>只对签约月结（付款方式 2）客户生效；散客预付由 {@link #isUnpaidPrepaid} 那条口径负责。
     * oms 侧额度服务不可用时按「未配置额度」放行（fail-open），避免额度服务抖动阻断全量调度。</p>
     */
    public static boolean isCreditEnabled(DynamicConfigService dynamicConfigService) {
        return readBoolean(dynamicConfigService, CREDIT_ENABLED_KEY);
    }

    private static boolean readBoolean(DynamicConfigService dynamicConfigService, String key) {
        if (dynamicConfigService == null) {
            return false;
        }
        try {
            return dynamicConfigService.getBoolean(key, false);
        } catch (Exception e) {
            log.warn("[支付闸门] 读取开关[{}]失败，按关闭处理: {}", key, e.getMessage());
            return false;
        }
    }

    /**
     * 未配置额度客户的默认授信额度（N2：5 万）。配置服务缺失 / 无该键 / 值非法时回落常量。
     */
    public static BigDecimal defaultCreditAmount(DynamicConfigService dynamicConfigService) {
        if (dynamicConfigService == null) {
            return DEFAULT_CREDIT_AMOUNT;
        }
        try {
            String raw = dynamicConfigService.get(CREDIT_DEFAULT_AMOUNT_KEY);
            if (raw == null || raw.isBlank()) {
                return DEFAULT_CREDIT_AMOUNT;
            }
            BigDecimal value = new BigDecimal(raw.trim());
            return value.signum() < 0 ? DEFAULT_CREDIT_AMOUNT : value;
        } catch (Exception e) {
            log.warn("[授信额度] 读取默认额度[{}]失败，按 {} 处理: {}",
                    CREDIT_DEFAULT_AMOUNT_KEY, DEFAULT_CREDIT_AMOUNT, e.getMessage());
            return DEFAULT_CREDIT_AMOUNT;
        }
    }

    /** 默认账期（N2：30 天）。配置服务缺失或值非法 / <=0 时回落常量。 */
    public static int defaultTermDays(DynamicConfigService dynamicConfigService) {
        if (dynamicConfigService == null) {
            return DEFAULT_CREDIT_TERM_DAYS;
        }
        try {
            int days = dynamicConfigService.getInt(CREDIT_DEFAULT_TERM_DAYS_KEY, DEFAULT_CREDIT_TERM_DAYS);
            return days > 0 ? days : DEFAULT_CREDIT_TERM_DAYS;
        } catch (Exception e) {
            log.warn("[授信额度] 读取默认账期[{}]失败，按 {} 天处理: {}",
                    CREDIT_DEFAULT_TERM_DAYS_KEY, DEFAULT_CREDIT_TERM_DAYS, e.getMessage());
            return DEFAULT_CREDIT_TERM_DAYS;
        }
    }

    /**
     * 是否属于「预付且未付」。
     *
     * @param paymentMethod 付款方式（1 预结 / 2 到付 / null 缺省）
     * @param paymentStatus 支付状态（1 未支付 / 2 已支付 / 3 已退款 / null 缺省）
     */
    public static boolean isUnpaidPrepaid(Integer paymentMethod, Integer paymentStatus) {
        boolean prepaid = paymentMethod == null || paymentMethod == PAYMENT_METHOD_PREPAID;
        if (!prepaid) {
            return false;
        }
        return !Integer.valueOf(PAYMENT_STATUS_PAID).equals(paymentStatus);
    }
}
