package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.List;

/**
 * 末端路线快照写入请求（《109》§4.3 DDL / 《110》§2.5 离线包数据源）。
 *
 * <p>链路：dispatch 末端 TSP 求解完成并回写 {@code route_seq} 之后，把当日完整路线
 * 经 {@code POST /terminal-route-snapshot/internal/upsert} 交给 work 落
 * {@code terminal_route_snapshot}；网点员工端弱网时再经 auth
 * {@code GET /api/staff/outlet/route-snapshot/{date}} 预下载。</p>
 *
 * <p>为什么由 work 写、而不是 dispatch 直连库：dispatch 侧无 MyBatis 实体/Mapper 基础设施，
 * 直连库要另配数据源；work 已有 MP 租户插件与填充约定，走内部端点一层更干净。</p>
 *
 * <p>{@code route_json} 口径与 auth 侧 {@code TerminalRouteVO.Point} 一致：
 * {@code [{seq, orderId, lat, lng}]}，按 seq 升序。</p>
 *
 * @author itxinfei
 * @since 2026-12-31
 */
@Data
public class TerminalRouteSnapshotDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 快照日期（业务日，必填） */
    private LocalDate date;

    /** 起点镇网点ID（同快递员跨网点时取点数最多的那个；全无网点为 null） */
    private Long stationId;

    /** 执行快递员ID（必填） */
    private Long courierId;

    /** 总里程（米） */
    private Integer totalMeters;

    /** 算法：1=贪心 2=贪心+2opt 3=分治 4=OR-Tools */
    private Integer algorithm;

    /** 路线落点（按 seq 升序，即新的派送顺序） */
    private List<Point> points;

    /**
     * 路线落点。
     */
    @Data
    public static class Point implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 顺序号（从 1 开始） */
        private Integer seq;

        /** 订单ID */
        private Long orderId;

        /** 纬度 */
        private Double lat;

        /** 经度 */
        private Double lng;
    }
}
