package com.itxinfei.logistics.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 网点离线队列批量提交结果（《110》§2.4）。
 *
 * <p>前端按 {@code synced} 语义处理：{@code succeeded}/{@code skipped} 的条目置 synced=1；
 * {@code failed} 置 synced=2 并展示 reason（第 4 次仍失败推站内信）；
 * {@code pending} 是「已接收但该 opType 后端尚未实现」，本地保留不做成功标记。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StaffOfflineSyncVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 本批条目总数 */
    private int total;

    /** 同步成功 */
    private int succeeded;

    /** 幂等跳过（此前已成功） */
    private int skipped;

    /** 同步失败 */
    private int failed;

    /** 已接收待实现（opType 后端未落地） */
    private int pending;

    /** 失败明细 */
    private List<Failure> failures = new ArrayList<>();

    /**
     * 单条失败原因。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Failure implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 业务单号（可能为空，如参数校验阶段就失败） */
        private String orderNo;

        /** 操作类型 */
        private String opType;

        /** 失败原因（直接展示给操作员） */
        private String reason;
    }
}
