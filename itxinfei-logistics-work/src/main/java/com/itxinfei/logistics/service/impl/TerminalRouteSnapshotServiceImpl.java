package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.DTO.TerminalRouteSnapshotDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.TerminalRouteSnapshot;
import com.itxinfei.logistics.mapper.TerminalRouteSnapshotMapper;
import com.itxinfei.logistics.service.ITerminalRouteSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 末端路线快照写入实现（口径见接口声明）。
 *
 * <p>写入策略：按唯一键 {@code (date, station_id, courier_id)} 先查后写——
 * 同一快递员同一天多次重算（如 netty 偏离自动触发）只保留一行、覆盖内容，
 * 避免快照表被重算次数撑大，也保证网点离线包永远读最新一次结果。</p>
 *
 * <p>{@code adjusted} 由调用方声明：系统重算（dispatch {@code /terminalRoute/recalculate}）
 * 不传、落 0；人工拖拽调序（{@code /terminalRoute/adjust}）显式传 1。覆盖同一行时按
 * 本次来源整列重写——系统重算覆盖人工调过的顺序即视为「重新生成」，如实改回 0，
 * 不留一个与当前 route_json 不符的 1。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TerminalRouteSnapshotServiceImpl implements ITerminalRouteSnapshotService {

    /** 算法兜底：贪心 + 2opt（dispatch 本地兜底引擎同值） */
    private static final int ALGORITHM_GREEDY_2OPT = 2;

    /** 系统自动生成 */
    private static final int ADJUSTED_NO = 0;

    /** 人工微调过（拖拽调序） */
    private static final int ADJUSTED_YES = 1;

    /** 逻辑删除：正常 */
    private static final int NOT_DELETED = 0;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final TerminalRouteSnapshotMapper snapshotMapper;

    @Override
    public int upsert(TerminalRouteSnapshotDTO dto) {
        if (dto == null || dto.getDate() == null || dto.getCourierId() == null) {
            log.warn("[路线快照] 写入参数不足，跳过: dto={}", dto);
            return 0;
        }
        if (dto.getPoints() == null || dto.getPoints().isEmpty()) {
            log.info("[路线快照] 无落点，不写快照: courierId={}, date={}", dto.getCourierId(), dto.getDate());
            return 0;
        }

        String routeJson;
        try {
            routeJson = MAPPER.writeValueAsString(dto.getPoints());
        } catch (Exception e) {
            // 序列化失败属代码/口径问题，直接暴露给调用方，不静默丢快照
            throw new XfException("路线快照序列化失败: " + e.getMessage());
        }

        LocalDateTime now = LocalDateTime.now();
        int algorithm = dto.getAlgorithm() == null ? ALGORITHM_GREEDY_2OPT : dto.getAlgorithm();
        int adjusted = resolveAdjusted(dto.getAdjusted());

        TerminalRouteSnapshot existing = snapshotMapper.selectOne(
                Wrappers.<TerminalRouteSnapshot>lambdaQuery()
                        .eq(TerminalRouteSnapshot::getDate, dto.getDate())
                        .eq(TerminalRouteSnapshot::getCourierId, dto.getCourierId())
                        .eq(dto.getStationId() != null, TerminalRouteSnapshot::getStationId, dto.getStationId())
                        .isNull(dto.getStationId() == null, TerminalRouteSnapshot::getStationId)
                        .last("limit 1"));

        if (existing != null) {
            TerminalRouteSnapshot update = new TerminalRouteSnapshot();
            update.setId(existing.getId());
            update.setRouteJson(routeJson);
            update.setTotalMeters(dto.getTotalMeters());
            update.setAlgorithm(algorithm);
            update.setGeneratedAt(now);
            update.setAdjusted(adjusted);
            update.setDeleted(NOT_DELETED);
            update.setUpdateTime(now);
            snapshotMapper.updateById(update);
            log.info("[路线快照] 覆盖已有快照: id={}, courierId={}, date={}, 点数={}, 里程={}m",
                    existing.getId(), dto.getCourierId(), dto.getDate(), dto.getPoints().size(), dto.getTotalMeters());
            return UPDATED;
        }

        TerminalRouteSnapshot insert = new TerminalRouteSnapshot();
        insert.setDate(dto.getDate());
        insert.setStationId(dto.getStationId());
        insert.setCourierId(dto.getCourierId());
        insert.setRouteJson(routeJson);
        insert.setTotalMeters(dto.getTotalMeters());
        insert.setAlgorithm(algorithm);
        insert.setGeneratedAt(now);
        insert.setAdjusted(adjusted);
        insert.setDeleted(NOT_DELETED);
        insert.setCreateTime(now);
        insert.setUpdateTime(now);
        snapshotMapper.insert(insert);
        log.info("[路线快照] 新增快照: id={}, courierId={}, date={}, 点数={}, 里程={}m",
                insert.getId(), dto.getCourierId(), dto.getDate(), dto.getPoints().size(), dto.getTotalMeters());
        return INSERTED;
    }

    /**
     * 归一化 {@code adjusted}：只认 1（人工调过），其余（含 null）一律按系统自动处理，
     * 避免上游传 2 / true 之类把 TINYINT 口径搞乱。
     */
    private int resolveAdjusted(Integer adjusted) {
        return adjusted != null && adjusted == ADJUSTED_YES ? ADJUSTED_YES : ADJUSTED_NO;
    }
}
