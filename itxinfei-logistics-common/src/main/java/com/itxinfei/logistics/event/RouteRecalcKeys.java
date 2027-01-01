package com.itxinfei.logistics.event;

import java.time.Duration;

/**
 * 路径重算相关的 Redis key 与站内信口径常量（M3《113》§SPEC-3.2.1）。
 *
 * <p>集中在此是为了让「写的一方」（dispatch）与「读的一方」（auth 的待推箱端点）
 * 只有这一个真源，避免两边各拼前缀导致键分裂。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public final class RouteRecalcKeys {

    private RouteRecalcKeys() {
    }

    /** 司机端待推箱 key 前缀：{@code lastRouteUpdate:{driverId}}（存 {@link DriverRouteChangeNotice} JSON） */
    public static final String LAST_ROUTE_UPDATE_KEY_PREFIX = "lastRouteUpdate:";

    /** 待推箱存活时长：7 天（覆盖司机长期离线后重新打开 App 的补发场景） */
    public static final Duration LAST_ROUTE_UPDATE_TTL = Duration.ofDays(7);

    /** 站内信 businessType：路线改道（与事件类型同串，便于按业务对象回溯） */
    public static final String BUSINESS_TYPE_ROUTE_CHANGED = "ROUTE_RECALCULATED";

    /** 站内信节点名：路线变更 */
    public static final String NODE_ROUTE_CHANGED = "ROUTE_CHANGED";
}
