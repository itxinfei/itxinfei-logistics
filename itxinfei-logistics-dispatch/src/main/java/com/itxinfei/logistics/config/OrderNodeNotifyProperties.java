package com.itxinfei.logistics.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 订单节点触达扫描配置（MSG-02 扩面：《55》MSG-02）。
 *
 * <p>绑定前缀 {@code xinfei.order.node-notify}。默认值即可用：每分钟跑一轮、
 * 回看 60 分钟、每轮每节点最多 200 单，覆盖「已取消 / 派送中 / 到达终端网点」三节点。</p>
 *
 * <p><b>窗口与重复</b>：窗口决定「状态回看多久」，取大可降低漏扫（进入状态的判定用
 * update_time 近似），但放太大会让同一单在窗口内被反复捞出；重复由站内信 uk_biz_node
 * 幂等挡住，实际不会重复投递，只是多几次空查。节点列表可在配置里裁剪，未登记的节点码会被跳过并告警。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@Component
@ConfigurationProperties(prefix = "xinfei.order.node-notify")
public class OrderNodeNotifyProperties {

    /** 总开关；关闭后任务只回执跳过，不扫库不投递 */
    private boolean enabled = true;

    /** 回看窗口（分钟）：update_time 在该窗口内才纳入扫描 */
    private int windowMinutes = 60;

    /** 单轮单节点扫描上限（防一轮捞全库打爆下游） */
    private int limitPerNode = 200;

    /** 启用的节点码（顺序即处理顺序）；可选 CANCELLED / DISPATCHING / ARRIVED_END */
    private List<String> nodes = List.of("CANCELLED", "DISPATCHING", "ARRIVED_END");
}
