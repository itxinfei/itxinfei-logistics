package com.itxinfei.logistics.support.courier.model;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 轨迹查询结果（111《111》§SPEC-2.1）。
 *
 * <p>未接入轨迹的渠道返回 {@link #unsupported(String)}，调用方按"渠道不支持"处理，
 * 不要当成"没有轨迹"——两者对前端展示含义不同。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
public class TrackResult {

    private boolean success;

    /** 渠道原始状态码或归一状态描述 */
    private String status;

    /** 轨迹节点（时间 + 描述），按渠道原样保留 */
    private List<String> traces = new ArrayList<>();

    private String reason;

    public static TrackResult unsupported(String reason) {
        TrackResult r = new TrackResult();
        r.setSuccess(false);
        r.setReason(reason);
        return r;
    }
}
