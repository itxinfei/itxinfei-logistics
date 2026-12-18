package com.itxinfei.logistics.state;

import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskAssignedStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态枚举契约单测（《65》Layer 1 · 《07》§〇之二 反幻觉闸）。
 *
 * <p>两件事：</p>
 * <ol>
 *   <li>锁死订单/取派件任务/运单三套状态枚举的 code 值域与 lookup 行为——
 *       F-02 的根因是「文档旧码 23xxx 与代码紧凑码并存」，此处把紧凑码固化为断言，
 *       任何一方改动都会在这里失败，而不是等到线上状态机拦截误判。</li>
 *   <li>扫描各模块 {@code src/main/java} 与仓库根 {@code sql} 目录的<b>非注释行</b>，
 *       禁止出现旧五位码 23000~23011。注释里保留旧码作为迁移对照是合法的，
 *       所以只匹配去掉行注释/javadoc 行之后的正文。</li>
 * </ol>
 */
public class OrderStatusContractTest {

    // ==================== 订单状态 ====================

    @Test
    public void testOrderStatusCodesAreCompactOneToTwelve() {
        OrderStatus[] values = OrderStatus.values();
        assertEquals(12, values.length, "订单状态数量应为 12（紧凑码 1~12）");

        Set<Integer> codes = EnumSet.allOf(OrderStatus.class).stream()
                .map(OrderStatus::getCode)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), codes,
                "订单状态 code 必须恰好是 1~12，不得混入旧五位码");
        assertFalse(codes.stream().anyMatch(c -> c >= 23000), "不得出现旧码");
    }

    @Test
    public void testOrderStatusValueMatchesConstantName() {
        for (OrderStatus s : OrderStatus.values()) {
            assertEquals(s.name(), s.getValue(),
                    "订单状态 value 应与常量名一致：" + s.name());
        }
    }

    @Test
    public void testOrderStatusLookup() {
        for (OrderStatus s : OrderStatus.values()) {
            assertSame(s, OrderStatus.lookup(s.getCode()));
        }
        assertNull(OrderStatus.lookup(null), "null 入参返回 null");
        assertNull(OrderStatus.lookup(0), "越界下界返回 null");
        assertNull(OrderStatus.lookup(13), "越界上界返回 null");
        assertNull(OrderStatus.lookup(23000), "旧码不应被识别");
    }

    // ==================== 取派件任务状态 ====================

    @Test
    public void testPickupDispatchTaskStatusContract() {
        PickupDispatchTaskStatus[] values = PickupDispatchTaskStatus.values();
        assertEquals(5, values.length);
        Set<Integer> codes = EnumSet.allOf(PickupDispatchTaskStatus.class).stream()
                .map(PickupDispatchTaskStatus::getCode)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(1, 2, 3, 4, 5), codes);
        for (PickupDispatchTaskStatus s : values) {
            assertSame(s, PickupDispatchTaskStatus.lookup(s.getCode()));
            assertNotNull(s.getValue(), "取派件任务状态必须有中文展示名：" + s.name());
        }
        assertNull(PickupDispatchTaskStatus.lookup(6));
        assertNull(PickupDispatchTaskStatus.lookup(null));
    }

    // ==================== 运单状态 ====================

    @Test
    public void testTransportOrderStatusContract() {
        TransportOrderStatus[] values = TransportOrderStatus.values();
        assertEquals(6, values.length);
        Set<Integer> codes = EnumSet.allOf(TransportOrderStatus.class).stream()
                .map(TransportOrderStatus::getCode)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(1, 2, 3, 4, 5, 6), codes);
        for (TransportOrderStatus s : values) {
            assertSame(s, TransportOrderStatus.lookup(s.getCode()));
            assertNotNull(s.getValue(), "运单状态必须有中文展示名：" + s.name());
        }
        assertNull(TransportOrderStatus.lookup(7));
        assertNull(TransportOrderStatus.lookup(null));
    }

    // ==================== 枚举命名一致性（2026-12-18 消歧守卫） ====================

    /**
     * 坑 1 守卫：司机作业单第 3 项原名 {@code CONFIRM}，与运输任务/取派件任务的
     * {@code CONFIRM}（code 3 = 待确认）<b>同 code 不同义</b>。
     * 2026-12-18 已更名为 {@code REASSIGNED}（code 不变），本断言锁死改名结果，
     * 任何人把旧名改回来都会在这里红。
     */
    @Test
    public void testDriverJobStatusHasNoAmbiguousConfirmConstant() {
        for (DriverJobStatus s : DriverJobStatus.values()) {
            assertNotEquals("CONFIRM", s.name(),
                    "司机作业单不得再有与运输任务/取派件任务同名的 CONFIRM 常量（code 3 = 改派）");
        }
        DriverJobStatus reassigned = DriverJobStatus.lookup(3);
        assertNotNull(reassigned, "司机作业单 code 3 必须存在");
        assertEquals("REASSIGNED", reassigned.name(), "code 3 常量名应为 REASSIGNED（改派）");
        assertEquals("改派", reassigned.getValue(), "code 3 中文含义应为改派");
        assertEquals(5, DriverJobStatus.values().length, "司机作业单状态数量应为 5");
    }

    /**
     * 坑 2 守卫：分配状态第 3 项原名 {@code MANUAL_DISTRIBUTED}，英文读作"已人工分配"，
     * 中文却是"<b>待</b>人工分配"，<b>英文与中文语义相反</b>。
     * 2026-12-18 已更名为 {@code TO_BE_MANUAL_DISTRIBUTED}（code 不变）。
     */
    @Test
    public void testAssignedStatusConstantNamesMatchChineseMeaning() {
        assertAssignedStatusNaming(TransportTaskAssignedStatus.values(), "运输任务");
        assertAssignedStatusNaming(PickupDispatchTaskAssignedStatus.values(), "取派件任务");
    }

    /**
     * 分配状态家族的通用命名规则：英文名以 {@code TO_BE_} 开头 ⇔ 中文以"待"开头。
     * 这条规则把"英文与中文语义相反"这类缺陷变成可执行断言，防止同类反向命名复发。
     */
    private <E extends Enum<E> & com.itxinfei.logistics.common.base.BaseStatusEnum<Integer, String>> void assertAssignedStatusNaming(
            E[] values, String domain) {
        for (E s : values) {
            boolean enIsPending = s.name().startsWith("TO_BE_");
            boolean cnIsPending = s.getValue() != null && s.getValue().startsWith("待");
            assertEquals(enIsPending, cnIsPending,
                    domain + "分配状态 [" + s.name() + "] 的英文名与中文含义不同向：" + s.getValue());
            assertNotEquals("MANUAL_DISTRIBUTED", s.name(),
                    domain + "分配状态不得再用旧名 MANUAL_DISTRIBUTED（英文读作已人工分配，与中文相反）");
        }
        E manual = null;
        for (E s : values) {
            if (Integer.valueOf(3).equals(s.getCode())) {
                manual = s;
            }
        }
        assertNotNull(manual, domain + "分配状态必须有 code 3");
        assertEquals("TO_BE_MANUAL_DISTRIBUTED", manual.name(), domain + "code 3 常量名应为 TO_BE_MANUAL_DISTRIBUTED");
        assertEquals("待人工分配", manual.getValue(), domain + "code 3 中文含义应为待人工分配");
    }

    /**
     * 坑 1 的"同 code 不同义"是<b>有意存在</b>的（三个业务域语义本就不同），
     * 但必须靠枚举类区分。本断言把它固化为显式事实：谁想合并 code 3 的语义会先在这里看到提醒。
     */
    @Test
    public void testCodeThreeSemanticsAreDistinctAcrossEnums() {
        String driverJob = DriverJobStatus.lookup(3).getValue();
        String transportTask = TransportTaskStatus.lookup(3).getValue();
        String pickupTask = PickupDispatchTaskStatus.lookup(3).getValue();

        assertNotEquals(driverJob, transportTask,
                "司机作业单 code 3（改派）与运输任务 code 3（待确认）语义必须不同，按枚举类区分");
        assertNotEquals(driverJob, pickupTask,
                "司机作业单 code 3（改派）与取派件任务 code 3（待确认）语义必须不同，按枚举类区分");
        assertEquals("待确认", transportTask);
        assertEquals("待确认", pickupTask);
    }

    // ==================== 反幻觉扫描 ====================

    /**
     * 旧码作为“状态字面量”使用时的上下文形态（防止把主键 ID、区域编码等长数字串误判为状态码）。
     * <p>只匹配有状态语义的调用/赋值/比较；SQL seed 不扫——INSERT 列与值分离，字面匹配已被证实会误伤
     * 以 230 开头的主键（如 {@code sql/20261210_message_template.sql} 的 2300000000001），故口径收窄到 Java。</p>
     */
    private static final Pattern LEGACY_STATUS_USAGE = Pattern.compile(
            "\\.setStatus\\(\\s*230(?:0[0-9]|1[01])\\b" +      // xxx.setStatus(23001)
            "|\\bstatus\\s*=\\s*230(?:0[0-9]|1[01])\\b" +          // status = 23001
                    "|==\\s*230(?:0[0-9]|1[01])\\b" +                                        // == 23001
                    "|case\\s+230(?:0[0-9]|1[01])\\b");                              // case 23001:

    @Test
    public void testNoLegacyStatusCodeHardcodedInJava() throws IOException {
        List<String> hits = new ArrayList<>();
        for (Path root : scanRoots(repoRoot())) {
            if (!Files.exists(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        .filter(p -> !p.toString().replace('\\', '/').contains("/target/"))
                        .forEach(p -> collectLegacyUsageHits(p, hits));
            }
        }
        assertTrue(hits.isEmpty(),
                "发现硬编码旧状态码（应改用枚举常量）：\n" + String.join("\n", hits));
    }

    private static void collectLegacyUsageHits(Path file, List<String> hits) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            hits.add(file + " 读取失败：" + e.getMessage());
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            String body = stripComment(lines.get(i));
            if (LEGACY_STATUS_USAGE.matcher(body).find()) {
                hits.add(file + ":" + (i + 1) + "  " + lines.get(i).trim());
            }
        }
    }

    /**
     * 去掉行注释并跳过 javadoc/块注释行，只留可执行内容。
     * 注释中保留旧码作为迁移对照属合法，不参与检测。
     */
    private static String stripComment(String line) {
        String t = line.trim();
        if (t.startsWith("*") || t.startsWith("/*") || t.startsWith("//")) {
            return "";
        }
        int idx = line.indexOf("//");
        return idx >= 0 ? line.substring(0, idx) : line;
    }

    /** 扫描根：各模块主源码与测试源码（测试里硬编码也属违规） */
    private static List<Path> scanRoots(Path root) {
        List<Path> roots = new ArrayList<>();
        try (Stream<Path> modules = Files.list(root)) {
            modules.filter(Files::isDirectory).forEach(m -> {
                addIfPresent(roots, m.resolve("src/main/java"));
                addIfPresent(roots, m.resolve("src/test/java"));
            });
        } catch (IOException e) {
            throw new IllegalStateException("列举模块目录失败：" + root, e);
        }
        return roots;
    }

    private static void addIfPresent(List<Path> roots, Path src) {
        if (Files.exists(src)) {
            roots.add(src);
        }
    }

    private static Path repoRoot() {
        Path dir = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null && !Files.exists(dir.resolve("itxinfei-logistics-work").resolve("pom.xml"))) {
            dir = dir.getParent();
        }
        assertNotNull(dir, "未能从 user.dir 定位仓库根：" + System.getProperty("user.dir"));
        return dir;
    }
}
