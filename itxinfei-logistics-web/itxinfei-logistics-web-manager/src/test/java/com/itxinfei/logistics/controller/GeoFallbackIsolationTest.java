package com.itxinfei.logistics.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 计费/考核侧与「直线降级近似」的隔离守卫（《141》§七 遗留项②，N-4 派生）。
 *
 * <p>契约：{@code RouteCacheKey.straightLineFallback} 产生的几何是<b>直线近似</b>
 * （时长按 30km/h 估算），只可用于展示与预览，<b>禁止</b>进入计费、里程考核、SLA 判定链路。
 * 《08》§M1 与《88》§SPEC-4.2 已把这写成文档口径，本测试把它变成<b>代码级约束</b>——
 * 一旦有人把 geo 路线代理接进计费/结算/KPI 类，这里直接红，而不是等线上算错钱。
 *
 * <p>注意 {@code MIN_SCANNED} 断言：本测试的价值取决于"确实扫到了文件"。
 * 路径解析失效会让违规数静默为 0（假绿），所以必须同时对扫描量下限做断言。
 */
@DisplayName("降级几何与计费/考核链路隔离")
class GeoFallbackIsolationTest {

    /** 计费/考核/结算/补贴侧的类（按模块路径识别） */
    private static final Pattern BILLING_PATH = Pattern.compile(
            "(?i)(profit|kpi|fee|settle|charge|billing|freight|subsidy)");

    /** 路线代理相关引用形态（含降级近似构造与端点路径） */
    private static final Pattern GEO_REF = Pattern.compile(
            "(RouteService|RouteClient|BaiduGeoClient|RouteCacheKey|DrivingRoute|straightLineFallback|/api/geo|geo/route|driving-route)");

    /** 至少扫到这么多计费类，否则说明仓库根路径解析已失效 */
    private static final int MIN_SCANNED = 100;

    @Test
    @DisplayName("计费/结算/KPI 源码不得引用路线代理或降级近似")
    void billingCodeMustNotDependOnGeoRoute() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();
        int scanned = 0;

        try (Stream<Path> paths = Files.walk(repoRoot)) {
            List<Path> candidates = paths
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .filter(p -> {
                        String s = p.toString().replace('\\', '/');
                        return s.contains("/src/main/java/")
                                && !s.contains("/target/")
                                && !s.contains("/node_modules/")
                                && !s.contains("/.docs-backup");
                    })
                    .filter(p -> BILLING_PATH.matcher(p.getFileName().toString()).find()
                            || BILLING_PATH.matcher(p.toString().replace('\\', '/')).find())
                    .toList();

            for (Path p : candidates) {
                scanned++;
                String src = Files.readString(p, StandardCharsets.UTF_8);
                var m = GEO_REF.matcher(src);
                if (m.find()) {
                    violations.add(repoRoot.relativize(p) + " → " + m.group(1));
                }
            }
        }

        // 防"假绿"：扫描量为 0 一定是路径解析坏了，而不是代码干净
        assertTrue(scanned >= MIN_SCANNED,
                "计费/考核类扫描量异常（实际 " + scanned + "，期望 ≥ " + MIN_SCANNED
                        + "）——仓库根解析可能失效，守卫已退化为空跑，须先修测试再信其结论。repoRoot=" + repoRoot);
        assertTrue(violations.isEmpty(),
                "计费/考核链路引用了路线代理或直线近似几何（禁止：降级值不可用于计费/里程考核/SLA，见《141》§七、《08》§M1）："
                        + String.join(" | ", violations));
    }

    private static Path findRepoRoot() {
        Path p = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && p != null; i++, p = p.getParent()) {
            if (Files.isDirectory(p.resolve("itxinfei-logistics-oms"))
                    && Files.isRegularFile(p.resolve("pom.xml"))) {
                return p;
            }
        }
        throw new IllegalStateException("未能从 user.dir 定位仓库根：" + System.getProperty("user.dir"));
    }
}
