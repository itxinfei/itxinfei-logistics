package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.PickupReminderDTO;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.service.MessageTemplateService;
import com.itxinfei.logistics.service.SmsNotificationService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 到件提醒任务（A-6 /《108》§3.1）
 *
 * <p>定时把超期未取的自提件推进通知状态并给客户发短信：满 7 天一催、满 14 天二催、
 * 超过 14 天置退回标记（{@code outlet_exception=2} + {@code pickup_notice_status=3}）。
 * 扫描与状态置位都在 oms（{@code /order/internal/pickup/remind-scan}，逐条 CAS），
 * 本任务只按返回结果发信——避免在 dispatch 复制订单查询与状态口径。</p>
 *
 * <p>Cron 在 xxl-job-admin 控制台按 JobHandler {@code outletReminderJob} 配置（建议每天一次），
 * 执行器沿用既有 xinfei-dispatch，不新增执行器。失败语义：任一轮扫描失败即 handleFail，
 * 与「本轮没人收到提醒必须可见」的既有口径一致；单条发送失败计入失败统计。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Slf4j
@Component
public class OutletReminderJob {

    /**
     * 单轮单档上限（与 oms 端点钳制一致）
     */
    private static final int BATCH_LIMIT = 200;

    @Autowired
    private OrderFeign orderFeign;

    @Autowired
    private SmsNotificationService smsNotificationService;

    @Autowired
    private MessageTemplateService messageTemplateService;

    @XxlJob("outletReminderJob")
    public void runJob() {
        if (!TenantJobSupport.canRun("outletReminderJob")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            int first = runStage(7, "order.pickup.remind7", "一催");
            int second = runStage(14, "order.pickup.remind14", "二催");
            int returned = runStage(15, "order.pickup.returning", "退回标记");
            String summary = "7天提醒=" + first + ", 14天提醒=" + second + ", 退回标记=" + returned;
            log.warn("[到件提醒] 本轮完成：{}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[到件提醒] 任务异常", e);
            XxlJobHelper.handleFail("到件提醒任务异常：" + e.getMessage());
        }
    }

    /**
     * 跑一个提醒档位：拉取已跃迁订单 → 逐条发短信。
     *
     * @param overdueDays 滞留天数阈值（7 / 14 / 15）
     * @param tplCode     后台短信模板编码（未配置用内置文案）
     * @param scene       场景名（日志用）
     * @return 成功发出短信的条数
     */
    private int runStage(int overdueDays, String tplCode, String scene) {
        List<PickupReminderDTO> orders;
        try {
            orders = orderFeign.remindScan(overdueDays, BATCH_LIMIT);
        } catch (Exception e) {
            log.error("[到件提醒] 扫描失败：stage={}, days={}", scene, overdueDays, e);
            throw new IllegalStateException("到件提醒扫描失败：" + scene, e);
        }
        if (orders == null || orders.isEmpty()) {
            return 0;
        }
        int sent = 0;
        for (PickupReminderDTO order : orders) {
            if (StringUtils.isBlank(order.getReceiverPhone())) {
                log.warn("[到件提醒] 订单[{}]无收件人手机号，跳过：stage={}", order.getOrderId(), scene);
                continue;
            }
            try {
                String content = render(scene, order);
                smsNotificationService.sendSms(order.getReceiverPhone(), content);
                sent++;
            } catch (Exception e) {
                log.error("[到件提醒] 单条发送失败：orderId={}, stage={}", order.getOrderId(), scene, e);
            }
        }
        if (sent != orders.size()) {
            // 部分失败必须让调度中心看到，不能静默成功
            throw new IllegalStateException("到件提醒部分失败：" + scene + " 扫描=" + orders.size() + " 发送=" + sent);
        }
        return sent;
    }

    /**
     * 渲染短信正文：优先后台模板，未配置回落内置文案。
     *
     * @param scene 场景名（一催/二催/退回标记）
     * @param order 待通知订单
     * @return 短信正文
     */
    private String render(String scene, PickupReminderDTO order) {
        String orderNo = StringUtils.defaultIfBlank(order.getOrderNo(), order.getOrderId());
        Map<String, String> vars = new HashMap<>(4);
        vars.put("orderNo", orderNo);
        vars.put("pickupCode", StringUtils.defaultIfBlank(order.getPickupCode(), "无"));
        String fallback;
        if ("退回标记".equals(scene)) {
            fallback = "您的订单" + orderNo + "超期未取，已转入退回流程，如有疑问请联系自提点或客服。";
        } else if ("二催".equals(scene)) {
            fallback = "您的订单" + orderNo + "已到自提点超过 14 天仍未取，将按退回流程处理，请尽快取件，取件码 "
                    + StringUtils.defaultIfBlank(order.getPickupCode(), "无") + "。";
        } else {
            fallback = "您的订单" + orderNo + "已到自提点超过 7 天，请尽快取件，取件码 "
                    + StringUtils.defaultIfBlank(order.getPickupCode(), "无") + "。";
        }
        return messageTemplateService.renderOrDefault(tpl(scene), vars, fallback);
    }

    /**
     * 取场景对应模板编码。
     *
     * @param scene 场景名
     * @return 模板编码
     */
    private String tpl(String scene) {
        switch (scene) {
            case "二催":
                return "order.pickup.remind14";
            case "退回标记":
                return "order.pickup.returning";
            default:
                return "order.pickup.remind7";
        }
    }
}
