package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.ordernode.OrderNodeNotifyResult;
import com.itxinfei.logistics.DTO.ordernode.OrderNodeNotifyRow;
import com.itxinfei.logistics.config.OrderNodeNotifyProperties;
import com.itxinfei.logistics.mapper.OrderNodeNotifyMapper;
import com.itxinfei.logistics.service.OrderCustomerNotifier;
import com.itxinfei.logistics.service.OrderNodeNotifyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单节点触达扫描实现（MSG-02 扩面）。
 *
 * <p>节点定义集中在 {@link #NODE_DEFS}：新增节点只要在这里加一条（状态码 + 模板编码 + 文案），
 * 扫描/投递/幂等全部复用，不用再动 Job 与 Mapper。</p>
 *
 * <p><b>投递顺序</b>：先投站内信（auth 侧 uk_biz_node 落库即「本节点已处理」标记），再发短信。
 * 已知边界：若站内信已投、短信随后真发送失败，因下一轮 SQL 的 NOT EXISTS 已排除该单，
 * 本轮窗口内不再重试；而 {@code SmsNotificationService} 对「渠道未配/未成功」只告警不抛异常，
 * 这类哑火本来也无法靠重试解决。短信通道自身的 Redis 去重（30 分钟）仍在，不会重复骚扰客户。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderNodeNotifyServiceImpl implements OrderNodeNotifyService {

    /** 站内信标题上限（sys_notify_record.title varchar(100)，留余量） */
    private static final int MAX_TITLE = 90;
    /** 站内信正文上限（sys_notify_record.content varchar(500)，留余量） */
    private static final int MAX_CONTENT = 480;
    /** 文案里的订单号占位符 */
    private static final String PLACEHOLDER_ORDER_NO = "{orderNo}";

    /**
     * 节点定义：节点码 → 触发状态 / 短信模板 / 站内信文案。
     *
     * <p>状态映射依据：
     * CANCELLED=12（OrderStatus.CANCELLED）；DISPATCHING=9（派送中）；
     * ARRIVED_END 对应订单侧 7 OUTLETS_EX_WAREHOUSE——work 域运单 ARRIVED_END(4) 完成时
     * {@code StateSyncServiceImpl#onTransportTaskComplete} 会把订单同步为该状态（见其 L117），
     * 故订单表用 7 近似「到达终端网点」。</p>
     */
    private static final Map<String, NodeDef> NODE_DEFS = Map.of(
            "CANCELLED", new NodeDef("CANCELLED", 12, "order.cancelled",
                    "订单已取消", "您的订单{orderNo}已取消，如有疑问请联系客服。"),
            "DISPATCHING", new NodeDef("DISPATCHING", 9, "order.dispatching",
                    "快件派送中", "您的订单{orderNo}正在派送中，请保持电话畅通。"),
            "ARRIVED_END", new NodeDef("ARRIVED_END", 7, "order.arrived_end",
                    "快件已到终端网点", "您的订单{orderNo}已到达终端网点，即将安排派送。"));

    private final OrderNodeNotifyMapper orderNodeNotifyMapper;

    private final OrderCustomerNotifier orderCustomerNotifier;

    private final OrderNodeNotifyProperties properties;

    @Override
    public OrderNodeNotifyResult scanAndNotify(long tenantId, LocalDateTime after) {
        List<String> nodes = properties.getNodes() == null ? List.of() : properties.getNodes();
        if (nodes.isEmpty()) {
            log.warn("[节点触达] 未配置节点列表（xinfei.order.node-notify.nodes），跳过本轮");
            return OrderNodeNotifyResult.empty(0);
        }

        int scanned = 0;
        int notified = 0;
        int skipped = 0;
        List<String> failures = new ArrayList<>();
        Map<String, Integer> perNode = new LinkedHashMap<>();

        for (String nodeCode : nodes) {
            NodeDef def = NODE_DEFS.get(nodeCode);
            if (def == null) {
                log.warn("[节点触达] 未知节点码，跳过: node={}", nodeCode);
                skipped++;
                continue;
            }
            try {
                List<OrderNodeNotifyRow> rows = orderNodeNotifyMapper.selectPendingOrders(
                        def.status(), nodeCode, tenantId, after, properties.getLimitPerNode());
                int count = 0;
                for (OrderNodeNotifyRow row : rows) {
                    scanned++;
                    String failure = deliver(def, row);
                    if (failure == null) {
                        count++;
                        notified++;
                    } else {
                        failures.add(failure);
                    }
                }
                perNode.put(nodeCode, count);
            } catch (Exception e) {
                log.error("[节点触达] 节点扫描/投递异常: tenant={}, node={}", tenantId, nodeCode, e);
                failures.add("租户" + tenantId + " 节点" + nodeCode + ":" + e.getMessage());
            }
        }

        log.info("[节点触达] 本轮结果 tenant={} 节点={} 扫描={} 新投={} 跳过={} 失败={} 明细={}",
                tenantId, perNode, scanned, notified, skipped, failures.size(), failures);
        return new OrderNodeNotifyResult(perNode.size(), scanned, notified, skipped, failures);
    }

    /**
     * 逐单投递两条通道。
     *
     * @return null=成功；非空=失败原因（进 failures）
     */
    private String deliver(NodeDef def, OrderNodeNotifyRow row) {
        if (row == null || row.getOrderId() == null) {
            return "订单行为空";
        }
        Long memberId = row.getMemberId();
        if (memberId == null) {
            log.info("[节点触达] 订单[{}]无下单会员，仅发短信: node={}", row.getOrderId(), def.node());
        }
        String orderNo = resolveOrderNo(row);
        String title = truncate(def.title().replace(PLACEHOLDER_ORDER_NO, orderNo), MAX_TITLE);
        String content = truncate(def.content().replace(PLACEHOLDER_ORDER_NO, orderNo), MAX_CONTENT);

        // 先站内信：auth 的 uk_biz_node 落库即本节点已处理标记（也是下一轮 SQL 的排除依据）
        if (memberId != null) {
            try {
                orderCustomerNotifier.pushCustomerNotify(String.valueOf(row.getOrderId()),
                        def.node(), title, content);
            } catch (Exception e) {
                return "orderId=" + row.getOrderId() + " node=" + def.node() + " 站内信:" + e.getMessage();
            }
        }

        // 再短信：模板未配置时 sendOrderSms 内部回落内置文案，异常同样被吞
        try {
            orderCustomerNotifier.sendOrderSms(String.valueOf(row.getOrderId()),
                    def.tplCode(), content);
        } catch (Exception e) {
            return "orderId=" + row.getOrderId() + " node=" + def.node() + " 短信:" + e.getMessage();
        }
        return null;
    }

    /** 订单号优先，缺失回落订单ID（保证文案里不会出现空括号） */
    private static String resolveOrderNo(OrderNodeNotifyRow row) {
        if (row.getOrderNo() != null && !row.getOrderNo().isBlank()) {
            return row.getOrderNo().trim();
        }
        return String.valueOf(row.getOrderId());
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    /**
     * 单个节点的扫描/文案定义。
     *
     * @param node     节点码（站内信幂等键的一部分，长度须 &le; 32）
     * @param status   oms_order.status
     * @param tplCode   短信模板编码（后台可改，未配置用兜底文案）
     * @param title     站内信标题（可含 {orderNo}）
     * @param content   站内信正文（可含 {orderNo}），同时作为短信兜底文案
     */
    record NodeDef(String node, int status, String tplCode, String title, String content) {
    }
}
