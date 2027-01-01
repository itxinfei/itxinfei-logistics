package com.itxinfei.logistics.task;

import com.itxinfei.logistics.DTO.ops.OpsAlert;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 告警站内信聚合单测（MON-03）。
 *
 * <p>幂等键是「类别 + 日期」，同类多条若逐条推会被去重丢弃，故必须先合并；
 * 这里只测纯函数 {@link OpsAlertScanTask#mergeByCategory}，不启 Spring。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
class OpsAlertScanTaskTest {

    @Test
    @DisplayName("单条告警：标题正文原样透传")
    void singleAlertKeepsTitleAndContent() {
        OpsAlert alert = new OpsAlert("MQ_NO_CONSUMER", OpsAlert.SEVERITY_WARN, "标题A", "正文A");

        List<OpsAlertScanTask.MergedNotice> merged = OpsAlertScanTask.mergeByCategory(List.of(alert));

        assertEquals(1, merged.size());
        assertEquals("标题A", merged.get(0).title());
        assertEquals("正文A", merged.get(0).content());
    }

    @Test
    @DisplayName("同类多条：合并成一条，标题标注项数，正文换行分隔")
    void sameCategoryMerged() {
        List<OpsAlert> alerts = List.of(
                new OpsAlert("MQ_NO_CONSUMER", OpsAlert.SEVERITY_WARN, "标题A", "队列1 积压 5"),
                new OpsAlert("MQ_NO_CONSUMER", OpsAlert.SEVERITY_WARN, "标题A", "队列2 积压 1"));

        List<OpsAlertScanTask.MergedNotice> merged = OpsAlertScanTask.mergeByCategory(alerts);

        assertEquals(1, merged.size());
        assertEquals("标题A（含 2 项）", merged.get(0).title());
        assertEquals("队列1 积压 5\n队列2 积压 1", merged.get(0).content());
    }

    @Test
    @DisplayName("不同类别各自一条，顺序按首次出现")
    void differentCategoriesStaySeparate() {
        List<OpsAlert> alerts = List.of(
                new OpsAlert("MQ_BACKLOG", OpsAlert.SEVERITY_WARN, "积压", "积压正文"),
                new OpsAlert("SIGN_COMPENSATION_FAILED", OpsAlert.SEVERITY_CRITICAL, "补偿", "补偿正文"),
                new OpsAlert("MQ_BACKLOG", OpsAlert.SEVERITY_WARN, "积压", "第二条积压"));

        List<OpsAlertScanTask.MergedNotice> merged = OpsAlertScanTask.mergeByCategory(alerts);

        assertEquals(2, merged.size());
        assertEquals("MQ_BACKLOG", merged.get(0).category());
        assertEquals("积压（含 2 项）", merged.get(0).title());
        assertEquals("SIGN_COMPENSATION_FAILED", merged.get(1).category());
        assertEquals("补偿", merged.get(1).title());
    }

    @Test
    @DisplayName("节点短码拼日期后不超过 node 列宽 32，且各类别互不相同")
    void nodeKeyFitsColumnWidth() {
        List<String> categories = List.of("MQ_NO_CONSUMER", "MQ_BACKLOG", "MQ_PROBE_FAILED", "OUTBOX_FAILED",
                "OUTBOX_STUCK", "SIGN_COMPENSATION_FAILED", "DB_PROBE_FAILED", "DISK_USAGE", "SOME_UNKNOWN_CATEGORY_XX");
        List<String> nodes = categories.stream().map(c -> OpsAlertScanTask.nodeKey(c) + "-20261231").toList();
        for (String node : nodes) {
            assertTrue(node.length() <= 32, "节点超列宽：" + node + " len=" + node.length());
        }
        assertEquals(nodes.size(), nodes.stream().distinct().count(), "短码重复会导致不同类别互相覆盖幂等键");
        assertEquals("SCF-20261231", OpsAlertScanTask.nodeKey("SIGN_COMPENSATION_FAILED") + "-20261231");
    }

    @Test
    @DisplayName("超长标题与正文截断，避免 varchar 溢出")
    void longTextTruncated() {
        String longTitle = "标题".repeat(60);
        String longContent = "内容".repeat(400);
        OpsAlert alert = new OpsAlert("MQ_BACKLOG", OpsAlert.SEVERITY_WARN, longTitle, longContent);

        OpsAlertScanTask.MergedNotice notice = OpsAlertScanTask.mergeByCategory(List.of(alert)).get(0);

        assertTrue(notice.title().length() <= 91, "标题含省略号不超过 91 字符，实际 " + notice.title().length());
        assertTrue(notice.content().length() <= 481, "正文含省略号不超过 481 字符，实际 " + notice.content().length());
        assertTrue(notice.title().endsWith("…"));
        assertTrue(notice.content().endsWith("…"));
    }
}
