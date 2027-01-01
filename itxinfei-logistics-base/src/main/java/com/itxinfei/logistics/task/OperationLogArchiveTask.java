package com.itxinfei.logistics.task;

import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 操作日志归档 Job（P0-7 / SL-02）。
 *
 * <p>《网络安全法》第二十一条要求网络日志留存不少于六个月。本 Job 每日一次，把
 * {@code sys_operation_log} 中早于保留期（默认 180 天）的记录分批搬到
 * {@code sys_operation_log_archive}，再从主表删除，主表始终保持轻量。</p>
 *
 * <p>幂等性：归档用 {@code INSERT IGNORE}（归档表主键与主表 id 一致，重复归档自动跳过）；
 * 归档与删除按同一时间条件 + {@code ORDER BY id} 分批推进，单批失败重跑安全。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-23
 */
@Slf4j
@Component
public class OperationLogArchiveTask {

    /** 合规下限：网络安全法第二十一条要求留存不少于 6 个月 */
    private static final int MIN_RETENTION_DAYS = 180;

    /** 单次执行最多轮数，防止异常数据导致 Job 长时间占用执行器线程 */
    private static final int MAX_ROUNDS = 200;

    /** 主表与归档表共有的业务列（显式列出，避免 SELECT * 在列序变化时错位） */
    private static final String COLUMNS = String.join(", ",
            "id", "tenant_id", "log_type", "module", "action_type", "title",
            "object_type", "object_id", "content", "before_value", "after_value",
            "operator_id", "operator_name", "request_uri", "request_method",
            "ip", "region", "device", "browser", "os",
            "status", "execution_time", "error_msg", "create_time");

    private final JdbcTemplate jdbcTemplate;

    /** 保留天数，默认 180；低于合规下限时 Job 拒绝执行 */
    @Value("${itxinfei-logistics.operation-log.retention-days:180}")
    private int retentionDays;

    /** 单批搬运条数，避免长事务与主从延迟 */
    @Value("${itxinfei-logistics.operation-log.archive-batch-size:5000}")
    private int archiveBatchSize;

    public OperationLogArchiveTask(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @XxlJob("operationLogArchiveTask")
    public void runJob() {
        if (retentionDays < MIN_RETENTION_DAYS) {
            String msg = "retention-days=" + retentionDays + " 低于合规下限 " + MIN_RETENTION_DAYS + " 天，拒绝执行";
            log.error("[操作日志归档] {}", msg);
            XxlJobHelper.handleFail(msg);
            return;
        }
        if (archiveBatchSize <= 0) {
            String msg = "archive-batch-size 非法: " + archiveBatchSize;
            log.error("[操作日志归档] {}", msg);
            XxlJobHelper.handleFail(msg);
            return;
        }
        XxlJobHelper.log("[操作日志归档] 保留天数={}，批大小={}", retentionDays, archiveBatchSize);

        long totalArchived = 0L;
        long totalDeleted = 0L;
        int rounds = 0;
        try {
            while (true) {
                rounds++;
                int archived = jdbcTemplate.update(
                        "INSERT IGNORE INTO sys_operation_log_archive (" + COLUMNS + ") "
                                + "SELECT " + COLUMNS + " FROM sys_operation_log "
                                + "WHERE create_time < DATE_SUB(NOW(), INTERVAL ? DAY) "
                                + "ORDER BY id LIMIT ?",
                        retentionDays, archiveBatchSize);
                int deleted = jdbcTemplate.update(
                        "DELETE FROM sys_operation_log "
                                + "WHERE create_time < DATE_SUB(NOW(), INTERVAL ? DAY) "
                                + "ORDER BY id LIMIT ?",
                        retentionDays, archiveBatchSize);
                totalArchived += archived;
                totalDeleted += deleted;
                XxlJobHelper.log("[操作日志归档] 第 {} 轮：归档 {} 条，删除 {} 条", rounds, archived, deleted);
                if (archived == 0 && deleted == 0) {
                    break;
                }
                if (rounds >= MAX_ROUNDS) {
                    XxlJobHelper.log("[操作日志归档] 达到单次 {} 轮上限，剩余留待下次执行", MAX_ROUNDS);
                    break;
                }
            }
            String summary = String.format("完成：共 %d 轮，归档 %d 条，删除 %d 条", rounds, totalArchived, totalDeleted);
            log.info("[操作日志归档] {}", summary);
            XxlJobHelper.handleSuccess(summary);
        } catch (Exception e) {
            log.error("[操作日志归档] 执行失败，已处理 归档={} 删除={}", totalArchived, totalDeleted, e);
            XxlJobHelper.handleFail("执行失败: " + e.getMessage());
        }
    }
}
