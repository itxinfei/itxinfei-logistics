package com.itxinfei.logistics.DTO.courier;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 渠道配额扫描结果（111《111》§SPEC-2.3）。
 *
 * <p>放在 base-domain：base 实现与 dispatch（经 Feign 调）共用同一个 DTO，
 * 避免 api 模块反向依赖实现模块。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
public class QuotaScanResult {

    /** 本次扫描的渠道数（quota > 0 且 enabled=1） */
    private int scanned;

    /** 本次因配额耗尽被自动停用的渠道数 */
    private int disabled;

    /** 需要告警的明细（WARN + CRITICAL 都在里面） */
    private List<QuotaAlert> alerts = new ArrayList<>();

    @Data
    public static class QuotaAlert {
        private String code;
        private String name;
        private int used;
        private int quota;
        private double percent;
        /** WARN / CRITICAL */
        private String severity;
        private String message;
    }

    public enum Severity {
        /** 未达预警线 */
        OK,
        /** 达到预警线但未耗尽 */
        WARN,
        /** 已用满（≥100%），渠道被自动停用 */
        CRITICAL
    }
}
