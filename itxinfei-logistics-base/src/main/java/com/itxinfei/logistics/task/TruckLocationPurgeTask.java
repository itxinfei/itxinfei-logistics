package com.itxinfei.logistics.task;

import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 车辆轨迹归档表清理 Job（P0-6 / VD-04）。
 *
 * <p>《道路运输车辆动态监督管理办法》第二十五条：违法驾驶信息及处理情况留存不少于 3 年。
 * 本 Job 每月执行一次，删除 {@code iot_truck_location_archive} 中
 * {@code retain_until} 已过期的记录；普通件 retain_until = report_time + 3 年，
 * 违法驾驶/事故关联件由业务侧延长，因此天然不会被误删。</p>
 *
 * <p>安全约束：<b>只删 retain_until 已过期</b>，绝不动热表；
 * 每轮删除前后都记日志（行数 + 时间范围），满足「删除前有日志可查」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-23
 */
@Slf4j
@Component
public class TruckLocationPurgeTask {

    /** 单次执行最多轮数，防止超大历史积压占满执行器线程 */
    private static final int MAX_ROUNDS = 200;

    private final JdbcTemplate jdbcTemplate;

    /** 单批删除条数 */
    @Value("${itxinfei-logistics.truck-location.purge-batch-size:5000}")
    private int purgeBatchSize;

    public TruckLocationPurgeTask(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @XxlJob("truckLocationPurgeTask")
    public void runJob() {
        if (purgeBatchSize <= 0) {
            String msg = "purge-batch-size 非法: " + purgeBatchSize;
            log.error("[轨迹清理] {}", msg);
            XxlJobHelper.handleFail(msg);
            return;
        }

        Long expired = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM iot_truck_location_archive WHERE retain_until < CURDATE()",
                Long.class);
        XxlJobHelper.log("[轨迹清理] 待清理（retain_until < 今日）共 {} 条，批大小={}", expired, purgeBatchSize);
        log.info("[轨迹清理] 待清理 {} 条", expired);
        if (expired == null || expired == 0L) {
            XxlJobHelper.handleSuccess("无需清理");
            return;
        }

        long totalDeleted = 0L;
        int rounds = 0;
        try {
            while (true) {
                rounds++;
                // 每轮先取本轮将被删除的时间范围，便于事后追查
                String range = jdbcTemplate.query(
                        "SELECT CONCAT(COALESCE(MIN(report_time), '-'), ' ~ ', COALESCE(MAX(report_time), '-')) "
                                + "FROM (SELECT report_time FROM iot_truck_location_archive "
                                + "WHERE retain_until < CURDATE() ORDER BY retain_until, id LIMIT ?) t",
                        rs -> rs.next() ? rs.getString(1) : "-",
                        purgeBatchSize);
                int deleted = jdbcTemplate.update(
                        "DELETE FROM iot_truck_location_archive "
                                + "WHERE retain_until < CURDATE() "
                                + "ORDER BY retain_until, id LIMIT ?",
                        purgeBatchSize);
                totalDeleted += deleted;
                XxlJobHelper.log("[轨迹清理] 第 {} 轮：删除 {} 条，时间范围 {}", rounds, deleted, range);
                log.info("[轨迹清理] 第 {} 轮：删除 {} 条，时间范围 {}", rounds, deleted, range);
                if (deleted < purgeBatchSize) {
                    break;
                }
                if (rounds >= MAX_ROUNDS) {
                    XxlJobHelper.log("[轨迹清理] 达到单次 {} 轮上限，剩余留待下次执行", MAX_ROUNDS);
                    break;
                }
            }
            String summary = String.format("完成：共 %d 轮，删除 %d 条（retain_until 已过期）", rounds, totalDeleted);
            log.info("[轨迹清理] {}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[轨迹清理] 执行失败，已删除 {}", totalDeleted, e);
            XxlJobHelper.handleFail("执行失败: " + e.getMessage());
        }
    }
}
