package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;

/**
 * 末端路线快照写入（《109》§4.3 DDL，《110》§2.5 离线包数据源）。
 *
 * <p>全仓此前只有 auth 侧只读（{@code TerminalRouteSnapshotService#getSnapshot}），
 * 没有任何写入入口，导致表恒为 0 行、网点离线包永远取不到数据。本服务补上写入端：
 * dispatch 末端 TSP 求解回写 {@code route_seq} 后，经内部端点把当日完整路线交过来。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public interface ITerminalRouteSnapshotService {

    /** 写入结果：新增 */
    int INSERTED = 1;

    /** 写入结果：覆盖当天已有快照（同日重算不新增行） */
    int UPDATED = 2;

    /**
     * 写入/覆盖当日路线快照（幂等）。
     *
     * <p>唯一键 {@code (date, station_id, courier_id)}：先按这三个条件查，命中则覆盖、
     * 未命中则新增。station_id 为 NULL 时 MySQL 唯一索引不去重，因此不能用
     * ON DUPLICATE KEY，必须由本方法先查后写。</p>
     *
     * @param dto 快照内容（date / courierId 必填，points 为空视为无需快照）
     * @return {@link #INSERTED} / {@link #UPDATED}；参数不足或无法落库返回 0
     */
    int upsert(TerminalRouteSnapshotDTO dto);
}
