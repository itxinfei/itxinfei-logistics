package com.itxinfei.logistics.DTO.ordernode;

/**
 * 一轮节点触达扫描的结果（MSG-02 扩面）。
 *
 * @param nodeCount 本轮处理的节点数（配置裁剪后）
 * @param scanned   扫描出的待触达订单行数（去重前）
 * @param notified  实际新投递的订单数
 * @param skipped   跳过数（无下单会员 / 幂等命中 / 参数不全）
 * @param failures  逐单失败明细（不为空即本轮未完全成功，Job 侧据此回执失败）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record OrderNodeNotifyResult(int nodeCount, int scanned, int notified, int skipped,
                                    java.util.List<String> failures) {

    /** 空结果（开关关闭或无节点配置时用） */
    public static OrderNodeNotifyResult empty(int nodeCount) {
        return new OrderNodeNotifyResult(nodeCount, 0, 0, 0, java.util.List.of());
    }
}
