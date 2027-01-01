package com.itxinfei.logistics.DTO.ops;

import java.util.List;

/**
 * 一轮运维告警扫描结果。
 *
 * @param scannedQueues     本轮读到的队列数（探测失败为 0）
 * @param scannedDiskStores 本轮检查的磁盘挂载点数
 * @param alerts            命中的告警（为空表示本轮健康）
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public record OpsAlertScanResult(int scannedQueues, int scannedDiskStores, List<OpsAlert> alerts) {

    /**
     * 告警条数。
     *
     * @return 条数
     */
    public int alertCount() {
        return alerts == null ? 0 : alerts.size();
    }
}
