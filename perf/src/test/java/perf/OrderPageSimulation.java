package perf;

import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.util.concurrent.ThreadLocalRandom;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.rampUsers;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

/**
 * 《110》§3.3 场景 1 的 dev 基线版：管理端订单分页查询（读链路）。
 *
 * <p>链路：gateway(8760) → web-manager(8161) → oms Feign → MySQL（含区划/机构批量补全）。
 * 选读链路做基线的原因：写链路（核销）需要可重复的业务单据与清理策略；
 * 且 dev 单机跑不出 §3.1 的 10000 站点 / TPS 5000 验收线，这里只出「同机同栈的真实基线」，
 * 不用于判定验收是否通过。</p>
 *
 * <p>参数（-D 传入，全部有默认值）：</p>
 * <ul>
 *   <li>{@code perf.baseUrl} 默认 {@code http://127.0.0.1:8760}</li>
 *   <li>{@code perf.token} 必填，管理端 Sa-Token（头名 {@code token}，见网关 {@code sa-token.token-name}）</li>
 *   <li>{@code perf.users} 并发用户数，默认 20</li>
 *   <li>{@code perf.rampSeconds} 爬坡秒数，默认 20</li>
 *   <li>{@code perf.durationSeconds} 每个用户持续秒数，默认 60</li>
 *   <li>{@code perf.pageSpread} 页码随机上限（1..N，默认 20，避免所有请求打同一页缓存）</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public class OrderPageSimulation extends Simulation {

    private static final String BASE_URL = System.getProperty("perf.baseUrl", "http://127.0.0.1:8760");
    private static final String TOKEN = System.getProperty("perf.token", "");
    private static final int USERS = Integer.parseInt(System.getProperty("perf.users", "20"));
    private static final int RAMP_SECONDS = Integer.parseInt(System.getProperty("perf.rampSeconds", "20"));
    private static final long DURATION_SECONDS = Long.parseLong(System.getProperty("perf.durationSeconds", "60"));
    private static final int PAGE_SPREAD = Integer.parseInt(System.getProperty("perf.pageSpread", "20"));

    private final HttpProtocolBuilder httpProtocol = http
            .baseUrl(BASE_URL)
            .header("token", TOKEN)
            .header("tenantId", "1")
            .contentTypeHeader("application/json")
            .acceptHeader("application/json");

    private final ScenarioBuilder queryPage = scenario("管理端订单分页查询")
            .during(DURATION_SECONDS)
            .on(
                    // OrderVo 分页字段为字符串（与管理端一致）；页码随机，避免恒定命中同一页
                    exec(http("POST /api/manager/order-manager/order/page")
                            .post("/api/manager/order-manager/order/page")
                            .body(StringBody(session -> "{\"page\":\""
                                    + ThreadLocalRandom.current().nextInt(1, PAGE_SPREAD + 1)
                                    + "\",\"pageSize\":\"10\"}"))
                            .check(status().is(200))
                            .check(jsonPath("$.code").is("0")))
            );

    {
        setUp(queryPage.injectOpen(rampUsers(USERS).during(RAMP_SECONDS)).protocols(httpProtocol))
                .maxDuration(RAMP_SECONDS + DURATION_SECONDS + 60);
    }
}
