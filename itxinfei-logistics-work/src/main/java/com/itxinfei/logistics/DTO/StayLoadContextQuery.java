package com.itxinfei.logistics.DTO;

import java.util.List;

/**
 * 停留点装卸货上下文批量查询入参（《93》§SPEC-3.6 第一级判定的跨域取数，M7 第二批）。
 *
 * <p><b>为什么批量</b>：在线链路按「一段停留一次」调用（一个窗口）；夜间回填按车聚合全天窗口一次调用，
 * 请求数＝车辆数。逐停留单独打 work 会把 work 打满。</p>
 *
 * <p><b>为什么显式传 tenantId</b>：调用方是 netty 消费者与 base 定时任务，均为系统态，
 * 没有登录态也没有网关注入的租户头；由调用方显式给出，work 侧 SQL 直接按租户过滤，
 * 不依赖 {@code TenantResolver} 的回落行为。</p>
 *
 * <p><b>时间格式</b>：沿用项目既有口径（{@code yyyy-MM-dd HH:mm:ss}，见
 * {@code GpsTraceController#parseParamTime}），不用 LocalDateTime 直收——本项目统一由服务端解析。</p>
 *
 * @param tenantId 租户ID（必须为正数）
 * @param truckId  车辆ID
 * @param windows  停留窗口（≤200 个；start 必须早于 end）
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public record StayLoadContextQuery(Long tenantId, Long truckId, List<Window> windows) {

    /**
     * 单个停留窗口（左闭右闭，与分类器的时间区间口径一致）。
     *
     * @param start     窗口起点（yyyy-MM-dd HH:mm:ss）
     * @param end       窗口终点
     * @param centerLng 停留中心经度（WGS84）：供 work 侧算网点覆盖，缺省 null 时 nearStation 恒 false
     * @param centerLat 停留中心纬度（WGS84）
     */
    public record Window(String start, String end, Double centerLng, Double centerLat) {
    }
}
