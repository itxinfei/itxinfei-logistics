package com.itxinfei.logistics.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.TerminalRouteVO;
import com.itxinfei.logistics.auth.entity.TerminalRouteSnapshot;
import com.itxinfei.logistics.auth.mapper.TerminalRouteSnapshotMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 末端路线快照读取（《110》§2.5 / 《109》§4.3）。
 *
 * <p>链路：网点员工端提前一天预下载离线包 → {@code GET /api/staff/outlet/route-snapshot/{date}}
 * （网关 {@code /api/staff/**} → auth，StripPrefix=1）→ 本服务按日期查 {@code terminal_route_snapshot}。</p>
 *
 * <p><b>范围（用户 2026-12-21 拍板 A 骨架方案）</b>：只做读。快照的生成（末端 TSP 排路、
 * 调度员一键触发、人工微调拖拽）属《109》，由它写入本表；本服务无写入口，不编造路线。
 * 故当前 {@code generated_at} 之前无数据时返回明确业务错误，前端提示「快照未生成」而不是空路线。</p>
 *
 * <p>查询口径：一天一份（唯一键 date+station+courier），理论上单条；若《109》侧出现同日多条
 * （如按快递员各一份），取 {@code generated_at} 最新的一条。逻辑删除列 deleted 未接 MP 插件，显式过滤。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TerminalRouteSnapshotService {

    /** 逻辑删除：正常 */
    private static final int NOT_DELETED = 0;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final TerminalRouteSnapshotMapper snapshotMapper;

    /**
     * 按日期取当日末端路线快照（一天 1 份）。
     *
     * @throws BizException 日期为空、当日快照未生成、快照 JSON 解析失败
     */
    public TerminalRouteVO getSnapshot(LocalDate date) {
        if (date == null) {
            throw BizException.validFail("日期不能为空");
        }

        TerminalRouteSnapshot snapshot = snapshotMapper.selectOne(Wrappers.<TerminalRouteSnapshot>lambdaQuery()
                .eq(TerminalRouteSnapshot::getDate, date)
                .eq(TerminalRouteSnapshot::getDeleted, NOT_DELETED)
                .orderByDesc(TerminalRouteSnapshot::getGeneratedAt)
                .last("limit 1"));
        if (snapshot == null) {
            throw BizException.validFail("该日路线快照尚未生成（" + date + "），请确认调度已完成末端排线");
        }

        List<TerminalRouteVO.Point> points = parsePoints(snapshot.getRouteJson());

        TerminalRouteVO vo = new TerminalRouteVO();
        vo.setDate(snapshot.getDate());
        vo.setStationId(snapshot.getStationId());
        vo.setCourierId(snapshot.getCourierId());
        vo.setPoints(points);
        vo.setTotalMeters(snapshot.getTotalMeters());
        // estimatedDurationSec 表内未存（《109》DDL 无此列），骨架阶段恒 null，待生成侧补
        vo.setAlgorithm(snapshot.getAlgorithm());
        vo.setAdjusted(snapshot.getAdjusted());
        vo.setGeneratedAt(snapshot.getGeneratedAt());
        return vo;
    }

    /**
     * 解析 route_json 为落点列表；空内容返回空列表，格式异常抛业务异常。
     */
    private List<TerminalRouteVO.Point> parsePoints(String routeJson) {
        if (!StringUtils.hasText(routeJson)) {
            return new ArrayList<>();
        }
        try {
            List<TerminalRouteVO.Point> points = MAPPER.readValue(routeJson,
                    new TypeReference<List<TerminalRouteVO.Point>>() {
                    });
            return points == null ? new ArrayList<>() : points;
        } catch (Exception e) {
            log.warn("[路线快照] route_json 解析失败 snapshot={}", routeJson, e);
            throw BizException.validFail("路线快照数据格式异常，请稍后重试");
        }
    }
}
