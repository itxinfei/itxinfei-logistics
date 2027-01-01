package com.itxinfei.logistics.task;

import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 车辆轨迹归档 Job（P0-6 / VD-04）。
 *
 * <p>《道路运输车辆动态监督管理办法》第二十五条：监控数据留存不少于 6 个月。
 * 本 Job 每日凌晨执行一次，把 {@code iot_truck_location} 中早于保留期（默认 6 个月）的
 * 轨迹点分批搬到 {@code iot_truck_location_archive}，再从热表删除，热表保持轻量、
 * 实时推流与轨迹查询不受历史数据拖累。</p>
 *
 * <p>幂等性：主键为雪花 ID（两侧不重叠），归档用 {@code INSERT IGNORE} 重复执行自动跳过；
 * 归档与删除按同一时间条件 + {@code ORDER BY id} 分批推进，单批失败重跑安全。</p>
 *
 * <p>违法关联件不在此处特殊处理：归档只是把数据搬到冷表并写入
 * {@code retain_until = report_time + 3 年}，业务侧认定违法驾驶/事故后把该值往后延，
 * 由 {@link TruckLocationPurgeTask} 按 retain_until 判定，避免归档阶段做业务判断。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-23
 */
@Slf4j
@Component
public class TruckLocationArchiveTask {

    /** 合规下限：监控数据留存不少于 6 个月 */
    private static final int MIN_RETENTION_MONTHS = 6;

    /** 单次执行最多轮数，防止异常数据长期占用执行器线程 */
    private static final int MAX_ROUNDS = 200;

    /** 热表与归档表共有的业务列（显式列出，避免 SELECT * 在列序变化时错位） */
    private static final String COLUMNS = String.join(", ",
            "id", "tenant_id", "business_id", "business_type", "name", "phone",
            "license_plate", "longitude", "latitude", "coord_system", "source", "team",
            "transport_task_id", "report_time", "create_time");

    private final JdbcTemplate jdbcTemplate;

    /** 保留月数，默认 6；低于合规下限时 Job 拒绝执行 */
    @Value("${itxinfei-logistics.truck-location.retention-months:6}")
    private int retentionMonths;

    /** 单批搬运条数，避免长事务与锁表 */
    @Value("${itxinfei-logistics.truck-location.archive-batch-size:5000}")
    private int archiveBatchSize;

    public TruckLocationArchiveTask(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @XxlJob("truckLocationArchiveTask")
    public void runJob() {
        if (retentionMonths < MIN_RETENTION_MONTHS) {
            String msg = "retention-months=" + retentionMonths + " 低于法规下限 " + MIN_RETENTION_MONTHS + " 个月，拒绝执行";
            log.error("[轨迹归档] {}", msg);
            XxlJobHelper.handleFail(msg);
            return;
        }
        if (archiveBatchSize <= 0) {
            String msg = "archive-batch-size 非法: " + archiveBatchSize;
            log.error("[轨迹归档] {}", msg);
            XxlJobHelper.handleFail(msg);
            return;
        }
        XxlJobHelper.log("[轨迹归档] 保留月数={}，批大小={}", retentionMonths, archiveBatchSize);

        long totalArchived = 0L;
        long totalDeleted = 0L;
        int rounds = 0;
        try {
            while (true) {
                rounds++;
                int archived = jdbcTemplate.update(
                        "INSERT IGNORE INTO iot_truck_location_archive (" + COLUMNS + ", archive_time, retain_until) "
                                + "SELECT " + COLUMNS + ", NOW(), DATE_ADD(report_time, INTERVAL 3 YEAR) "
                                + "FROM iot_truck_location "
                                + "WHERE report_time < DATE_SUB(NOW(), INTERVAL ? MONTH) "
                                + "ORDER BY id LIMIT ?",
                        retentionMonths, archiveBatchSize);
                int deleted = jdbcTemplate.update(
                        "DELETE FROM iot_truck_location "
                                + "WHERE report_time < DATE_SUB(NOW(), INTERVAL ? MONTH) "
                                + "ORDER BY id LIMIT ?",
                        retentionMonths, archiveBatchSize);
                totalArchived += archived;
                totalDeleted += deleted;
                XxlJobHelper.log("[轨迹归档] 第 {} 轮：归档 {} 条，删除 {} 条", rounds, archived, deleted);
                if (archived == 0 && deleted == 0) {
                    break;
                }
                if (rounds >= MAX_ROUNDS) {
                    XxlJobHelper.log("[轨迹归档] 达到单次 {} 轮上限，剩余留待下次执行", MAX_ROUNDS);
                    break;
                }
            }
            String summary = String.format("完成：共 %d 轮，归档 %d 条，删除 %d 条", rounds, totalArchived, totalDeleted);
            log.info("[轨迹归档] {}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[轨迹归档] 执行失败，已处理 归档={} 删除={}", totalArchived, totalDeleted, e);
            XxlJobHelper.handleFail("执行失败: " + e.getMessage());
        }
    }
}
