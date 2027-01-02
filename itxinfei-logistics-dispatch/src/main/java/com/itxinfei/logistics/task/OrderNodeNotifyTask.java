package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.ordernode.OrderNodeNotifyResult;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.config.OrderNodeNotifyProperties;
import com.itxinfei.logistics.service.OrderNodeNotifyService;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 订单节点触达扫描任务（MSG-02 扩面：《55》MSG-02，xxl-job handler {@code orderNodeNotifyTask}，建议每 1 分钟）。
 *
 * <p>补齐事件驱动到不了的三个客户敏感节点：<b>已取消</b> / <b>派送中</b> / <b>到达终端网点</b>
 * （前两个 oms 状态变更，第三个 work 运单 ARRIVED_END 同步成订单状态后落库）。
 * 选扫描式而非领域事件，是因为单体形态下 RabbitMQ 关闭、oms/work 的事件到不了 dispatch；
 * 扫描式微服务/单体跑同一份代码，双形态铁律自守（代价：时效＝Job 周期）。</p>
 *
 * <p><b>任务参数</b>（必填 tenantIds，可多租户逗号分隔）：<pre>tenantIds=1</pre>
 * 系统态调度线程没有请求头，多租户拦截器会回落租户 0，带租户 0 扫全库是明确禁止的
 * （同 {@code opsAlertScanTask} 口径）。</p>
 *
 * <p><b>幂等</b>：站内信侧由 auth 的 uk_biz_node（租户+接收人类型+ORDER+订单id+node）去重，
 * SQL 也用同一口径先排除一轮；短信侧由 {@code OrderCustomerNotifier} 的「订单+模板」30 分钟 Redis 键去重。
 * 同一节点只会触达一次。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class OrderNodeNotifyTask {

    private static final Pattern TENANT_IDS_PATTERN =
            // 比 opsAlertScanTask 多容忍逗号后的空白（控制台填参常写成 "tenantIds=1, 2"）
            Pattern.compile("tenantIds\\s*=\\s*([0-9,\\s\\-]+)", Pattern.CASE_INSENSITIVE);

    @Autowired
    private OrderNodeNotifyService orderNodeNotifyService;

    @Autowired
    private OrderNodeNotifyProperties properties;

    @XxlJob("orderNodeNotifyTask")
    public void runJob() {
        if (!properties.isEnabled()) {
            XxlJobHelper.handleSuccess("订单节点触达开关关闭（xinfei.order.node-notify.enabled=false），跳过本轮");
            return;
        }
        if (!TenantJobSupport.canRun("orderNodeNotifyTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        String param = XxlJobHelper.getJobParam();
        List<Long> tenantIds = parseTenantIds(param);
        if (tenantIds.isEmpty()) {
            log.error("[节点触达] 缺少 tenantIds 参数，拒绝带租户0执行，param={}", param);
            XxlJobHelper.handleFail("缺少 tenantIds 参数（示例：tenantIds=1）");
            return;
        }

        LocalDateTime after = LocalDateTime.now().minusMinutes(properties.getWindowMinutes());
        int notifiedTotal = 0;
        int scannedTotal = 0;
        List<String> failures = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantContextHolder.setTenantId(tenantId);
            try {
                OrderNodeNotifyResult result = orderNodeNotifyService.scanAndNotify(tenantId, after);
                scannedTotal += result.scanned();
                notifiedTotal += result.notified();
                failures.addAll(result.failures());
            } catch (Exception e) {
                log.error("[节点触达] 租户{}本轮异常", tenantId, e);
                failures.add("租户" + tenantId + ":" + e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }

        String summary = "订单节点触达：扫描 " + scannedTotal + " 单，新投递 " + notifiedTotal + " 单";
        if (!failures.isEmpty()) {
            summary += "；失败明细：" + String.join("；", failures);
            log.error("[节点触达] {}", summary);
            XxlJobHelper.handleFail(summary);
            return;
        }
        if (notifiedTotal > 0) {
            log.info("[节点触达] {}", summary);
        }
        XxlJobHelper.handleSuccess(summary);
    }

    /**
     * 解析 tenantIds（逗号分隔，允许空格）；非法项忽略，全部非法视为缺失。
     *
     * @param jobParam xxl-job 任务参数原文
     * @return 去重后的合法租户列表（只保留 &gt; 0）
     */
    static List<Long> parseTenantIds(String jobParam) {
        List<Long> ids = new ArrayList<>();
        if (jobParam == null || jobParam.isBlank()) {
            return ids;
        }
        Matcher matcher = TENANT_IDS_PATTERN.matcher(jobParam.trim());
        if (!matcher.find()) {
            return ids;
        }
        for (String part : matcher.group(1).split(",")) {
            try {
                long v = Long.parseLong(part.trim());
                if (v > 0 && !ids.contains(v)) {
                    ids.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 单个非法项忽略，不阻断其余租户
            }
        }
        return ids;
    }
}
