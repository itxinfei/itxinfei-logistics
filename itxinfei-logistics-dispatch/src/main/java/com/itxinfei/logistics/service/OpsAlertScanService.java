package com.itxinfei.logistics.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.DTO.ops.OpsAlert;
import com.itxinfei.logistics.DTO.ops.OpsAlertScanResult;
import com.itxinfei.logistics.DTO.ops.RabbitQueueStat;
import com.itxinfei.logistics.config.OpsAlertProperties;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.mapper.OpsAlertScanMapper;
import com.itxinfei.logistics.utils.QueueStatsTransport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 运维告警扫描（MON-03 最小可观测，《135》§0.3 B 组：traceId + 4 类告警）。
 *
 * <p>本轮落地其中三类可自动取证的部分（traceId 全链路已由网关
 * {@code RequestLogFilter} + 下游拦截器 + logback pattern 实现，不在本类范围）：</p>
 * <ol>
 *   <li><b>MQ 堆积</b>：读 RabbitMQ 管理接口 {@code /api/queues}，
 *       无人消费且有积压，或积压达到阈值即告警；</li>
 *   <li><b>补偿/待发失败</b>：三张待发箱 status=2（重试超限）与
 *       签收回调补偿 status=2（失败待人工）任一条即 CRITICAL；</li>
 *   <li><b>待发卡住</b>：status=0 且创建超过 {@code outboxStuckHours} 小时；</li>
 *   <li><b>磁盘</b>：应用所在主机挂载点使用率达到阈值（可选，默认 90%）。</li>
 * </ol>
 *
 * <p>扫描自身永不抛异常：单项依赖不可用只产出一条 WARN，其余项照常判，
 * 避免「RabbitMQ 挂了连 outbox 失败也一起看不到」。日志不打账号与口令。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OpsAlertScanService {

    /** RabbitMQ 管理接口路径 */
    private static final String QUEUES_PATH = "/api/queues";

    private final OpsAlertScanMapper opsAlertScanMapper;

    private final QueueStatsTransport queueStatsTransport;

    private final OpsAlertProperties properties;

    /**
     * 专用解析器：dispatch 容器内没有可直接注入的 {@code ObjectMapper} bean
     * （启动实测 {@code No qualifying bean of type ObjectMapper}），
     * 且这里只解析管理接口的固定结构，避免与业务序列化配置耦合。
     */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * 单租户扫描一轮。
     *
     * @param tenantId 租户
     * @return 扫描结果（告警列表可能为空）
     */
    public OpsAlertScanResult scan(long tenantId) {
        List<OpsAlert> alerts = new ArrayList<>();
        // 三张待发箱/补偿表的租户过滤由 MyBatis 多租户拦截器按线程租户自动追加，
        // 这里必须显式绑定，否则拦截器回落租户 0，所有计数恒为空（2026-12-31 实测踩坑）。
        Long previous = TenantContextHolder.getTenantId();
        TenantContextHolder.setTenantId(tenantId);
        try {
            int queueCount = scanQueues(alerts);
            scanOutbox(tenantId, alerts);
            int diskCount = scanDisk(alerts);
            return new OpsAlertScanResult(queueCount, diskCount, alerts);
        } finally {
            if (previous == null) {
                TenantContextHolder.clear();
            } else {
                TenantContextHolder.setTenantId(previous);
            }
        }
    }

    // ---------------------------------------------------------------- MQ 堆积

    /** 读队列并判定；探测失败产出一条 WARN，不影响后续判定 */
    private int scanQueues(List<OpsAlert> alerts) {
        List<RabbitQueueStat> queues;
        try {
            queues = fetchQueues();
        } catch (Exception e) {
            log.warn("[运维告警] RabbitMQ 队列探测失败：{}", e.getMessage());
            alerts.add(new OpsAlert("MQ_PROBE_FAILED", OpsAlert.SEVERITY_WARN,
                    "运维告警：RabbitMQ 队列探测失败",
                    "RabbitMQ 管理接口本次不可达（" + e.getMessage() + "），本轮无法判断队列堆积。"
                            + "请检查 15672 管理台与账号是否可用。"));
            return 0;
        }
        int threshold = Math.max(1, properties.getQueueReadyThreshold());
        for (RabbitQueueStat q : queues) {
            if (q.noConsumerWithBacklog()) {
                alerts.add(new OpsAlert("MQ_NO_CONSUMER", OpsAlert.SEVERITY_WARN,
                        "运维告警：队列无消费者但仍有积压 —— " + q.name(),
                        "队列：" + q.name() + "；待消费：" + q.ready() + " 条；未确认：" + q.unacked()
                                + " 条；消费者：0。该队列当前没有消费端，消息会一直留在 broker。"
                                + "请确认对应服务是否在运行、@RabbitListener 是否绑定成功。"));
                continue;
            }
            if (q.backlog() >= threshold) {
                alerts.add(new OpsAlert("MQ_BACKLOG", OpsAlert.SEVERITY_WARN,
                        "运维告警：队列积压超阈值 —— " + q.name(),
                        "队列：" + q.name() + "；待消费：" + q.ready() + " 条；未确认：" + q.unacked()
                                + " 条；积压合计：" + q.backlog() + " 条，已达阈值 " + threshold
                                + "；消费者：" + q.consumers() + "。请检查消费速率与是否有消费异常堆积。"));
            }
        }
        return queues.size();
    }

    /**
     * 调管理接口并解析为队列快照。
     *
     * @return 队列列表
     * @throws IllegalStateException 接口不可达或返回体不是数组
     */
    private List<RabbitQueueStat> fetchQueues() {
        String baseUrl = properties.getRabbitManagementUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("未配置 RabbitMQ 管理接口地址");
        }
        String url = (baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl) + QUEUES_PATH;
        String user = properties.getRabbitManagementUsername() == null ? "" : properties.getRabbitManagementUsername();
        String pass = properties.getRabbitManagementPassword() == null ? "" : properties.getRabbitManagementPassword();
        String auth = "Basic " + Base64.getEncoder()
                .encodeToString((user + ":" + pass).getBytes(StandardCharsets.UTF_8));
        String body = queueStatsTransport.get(url, auth, properties.getRabbitManagementTimeoutMs());

        JsonNode root;
        try {
            root = OBJECT_MAPPER.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException("管理接口返回体不是合法 JSON", e);
        }
        if (root == null || !root.isArray()) {
            throw new IllegalStateException("管理接口返回体不是队列数组");
        }
        List<RabbitQueueStat> list = new ArrayList<>(root.size());
        for (JsonNode node : root) {
            list.add(new RabbitQueueStat(
                    node.path("name").asText(""),
                    node.path("state").asText(""),
                    node.path("messages_ready").asLong(0L),
                    node.path("messages_unacknowledged").asLong(0L),
                    node.path("consumers").asInt(0)));
        }
        return list;
    }

    // ------------------------------------------------------- 待发箱 / 补偿失败

    /** 三类失败信号 + 卡住的待发箱；查库异常只产出一条 WARN */
    private void scanOutbox(long tenantId, List<OpsAlert> alerts) {
        try {
            long settlementFailed = opsAlertScanMapper.countSettlementOutboxFailed();
            long outletStockFailed = opsAlertScanMapper.countOutletStockOutboxFailed();
            long eventFailed = opsAlertScanMapper.countEventOutboxFailed(tenantId);
            long signFailed = opsAlertScanMapper.countSignCompensationFailed();

            long outboxFailedTotal = settlementFailed + outletStockFailed + eventFailed;
            if (outboxFailedTotal > 0) {
                alerts.add(new OpsAlert("OUTBOX_FAILED", OpsAlert.SEVERITY_CRITICAL,
                        "运维告警：待发箱有发送失败记录（重试已超限）",
                        "租户：" + tenantId
                                + "；结算待发箱失败：" + settlementFailed
                                + "；网点库存待发箱失败：" + outletStockFailed
                                + "；领域事件待发箱失败：" + eventFailed
                                + "。这些消息已停止自动重试，下游永远收不到；"
                                + "请核对 error_msg 后人工补发或清理。"));
            }
            if (signFailed > 0) {
                alerts.add(new OpsAlert("SIGN_COMPENSATION_FAILED", OpsAlert.SEVERITY_CRITICAL,
                        "运维告警：签收回调补偿失败待人工",
                        "租户：" + tenantId + "；work_sign_compensation 状态=失败待人工 共 " + signFailed
                                + " 条。三方状态已不一致且重试超限，需要人工介入对齐签收状态。"));
            }

            int stuckHours = properties.getOutboxStuckHours();
            if (stuckHours > 0) {
                long settlementStuck = opsAlertScanMapper.countSettlementOutboxStuck(stuckHours);
                long outletStockStuck = opsAlertScanMapper.countOutletStockOutboxStuck(stuckHours);
                long eventStuck = opsAlertScanMapper.countEventOutboxStuck(tenantId, stuckHours);
                long stuckTotal = settlementStuck + outletStockStuck + eventStuck;
                if (stuckTotal > 0) {
                    alerts.add(new OpsAlert("OUTBOX_STUCK", OpsAlert.SEVERITY_WARN,
                            "运维告警：待发箱有长时间未发出的记录",
                            "租户：" + tenantId
                                    + "；结算待发箱：" + settlementStuck
                                    + "；网点库存待发箱：" + outletStockStuck
                                    + "；领域事件待发箱：" + eventStuck
                                    + "（状态=待发且创建超过 " + stuckHours + " 小时）。"
                                    + "请确认对应重试任务是否在调度、MQ 是否可达。"));
                }
            }
        } catch (Exception e) {
            log.warn("[运维告警] 待发箱/补偿统计失败 tenantId={}：{}", tenantId, e.getMessage());
            alerts.add(new OpsAlert("DB_PROBE_FAILED", OpsAlert.SEVERITY_WARN,
                    "运维告警：待发箱/补偿统计失败",
                    "租户：" + tenantId + "；本轮无法读取待发箱与签收补偿状态（" + e.getMessage()
                            + "）。请检查数据库连通性与相关表是否存在。"));
        }
    }

    // ------------------------------------------------------------------ 磁盘

    /** 本机挂载点使用率；同一轮所有超标挂载点合并成一条，避免刷屏 */
    private int scanDisk(List<OpsAlert> alerts) {
        int threshold = properties.getDiskUsagePercent();
        if (threshold <= 0) {
            return 0;
        }
        List<String> over = new ArrayList<>();
        int counted = 0;
        for (FileStore store : FileSystems.getDefault().getFileStores()) {
            try {
                long total = store.getTotalSpace();
                if (total <= 0) {
                    continue;
                }
                counted++;
                long usable = store.getUsableSpace();
                int usedPercent = (int) (100L - (usable * 100L / total));
                if (usedPercent >= threshold) {
                    over.add(store.name() + " 使用率 " + usedPercent + "%");
                }
            } catch (Exception ignored) {
                // 单个挂载点读不到（如已卸载的网络盘）不影响其余挂载点
            }
        }
        if (!over.isEmpty()) {
            alerts.add(new OpsAlert("DISK_USAGE", OpsAlert.SEVERITY_WARN,
                    "运维告警：磁盘使用率达到阈值",
                    "阈值 " + threshold + "%；" + String.join("；", over)
                            + "。请清理日志或扩容，磁盘写满会导致服务整体不可用。"));
        }
        return counted;
    }
}
