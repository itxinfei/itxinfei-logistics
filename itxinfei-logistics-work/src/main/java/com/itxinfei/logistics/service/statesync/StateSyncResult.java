package com.itxinfei.logistics.service.statesync;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 跨端状态联动结果：成功/失败计数 + 逐运单明细，供调用方做日志告警与补偿。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
public class StateSyncResult {

    private int successCount;
    private int failCount;
    private final List<String> failures = new ArrayList<>();

    public boolean hasFailures() {
        return !failures.isEmpty();
    }

    public void incrementSuccess() {
        successCount++;
    }

    public void incrementFail(String detail) {
        failCount++;
        failures.add(detail);
    }

    public int getSuccessCount() { return successCount; }
    public int getFailCount() { return failCount; }
    public List<String> getFailures() { return Collections.unmodifiableList(failures); }

    @Override
    public String toString() {
        return String.format("StateSyncResult{success=%d, fail=%d, failures=%s}",
                successCount, failCount, failures);
    }
}
