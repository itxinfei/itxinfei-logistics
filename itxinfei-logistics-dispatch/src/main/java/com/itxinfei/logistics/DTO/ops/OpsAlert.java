package com.itxinfei.logistics.DTO.ops;

/**
 * 一条运维告警（MON-03 最小可观测）。
 *
 * @param category 告警类别码，用于站内信幂等键与后续筛选（如 {@code MQ_BACKLOG}）
 * @param severity 级别：{@code WARN} 或 {@code CRITICAL}
 * @param title    站内信标题
 * @param content  站内信正文（纯文本，不含明文凭据）
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public record OpsAlert(String category, String severity, String title, String content) {

    /** 级别：需关注 */
    public static final String SEVERITY_WARN = "WARN";

    /** 级别：需立即处理 */
    public static final String SEVERITY_CRITICAL = "CRITICAL";
}
