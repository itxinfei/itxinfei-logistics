package perf;

import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.util.UUID;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.rampUsers;
import static io.gatling.javaapi.core.CoreDsl.repeat;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

/**
 * 《110》§3.3 场景 3 的 dev 基线版：弱网离线同步 1000 站点 × 50 条。
 *
 * <p>链路：gateway(8760) → auth(9000) → {@code /api/staff/outlet/offline-sync}（今天刚修掉
 * {@code StripPrefix} 错位，修前经网关恒 404）。请求总量 = {@code perf.sites} × 1，每请求
 * {@code perf.batchSize} 条，即默认 1000 站点 × 50 条 = 50,000 条离线事件。</p>
 *
 * <p>为什么 payload 故意留空：真实核销会调 OMS 把订单 9→10 并扣库存，压测会污染业务数据且不可重放。
 * 空 payload 走的是<b>完整链路</b>（网关鉴权 → 批量预查 → 逐条落库），只是每条都以
 * 「缺少有效的订单ID」记为失败记录——测的是渠道吞吐与落库能力，不是核销业务逻辑。
 * 压完记得按 {@code order_no like 'PERF3-%'} 清理 {@code staff_offline_sync_record}。</p>
 *
 * <p>参数（-D 传入）：</p>
 * <ul>
 *   <li>{@code perf.baseUrl} 默认 {@code http://127.0.0.1:8760}</li>
 *   <li>{@code perf.token} 必填，管理端 Sa-Token（头名 {@code token}，需 {@code sys:outlet:offline-sync} 权限）</li>
 *   <li>{@code perf.sites} 站点（请求）数，默认 1000</li>
 *   <li>{@code perf.batchSize} 每站点离线条数，默认 50（接口上限 100）</li>
 *   <li>{@code perf.users} 并发用户数，默认 100</li>
 *   <li>{@code perf.rampSeconds} 爬坡秒数，默认 10</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public class WeaknetOfflineSimulation extends Simulation {

    private static final String BASE_URL = System.getProperty("perf.baseUrl", "http://127.0.0.1:8760");
    private static final String TOKEN = System.getProperty("perf.token", "");
    private static final int SITES = Integer.parseInt(System.getProperty("perf.sites", "1000"));
    private static final int BATCH_SIZE = Integer.parseInt(System.getProperty("perf.batchSize", "50"));
    private static final int USERS = Integer.parseInt(System.getProperty("perf.users", "100"));
    private static final int RAMP_SECONDS = Integer.parseInt(System.getProperty("perf.rampSeconds", "10"));

    /** 每个用户要打几次，才能凑够 SITES 个请求。 */
    private static final int TIMES = Math.max(1, (SITES + USERS - 1) / USERS);

    private final HttpProtocolBuilder httpProtocol = http
            .baseUrl(BASE_URL)
            .header("token", TOKEN)
            .header("tenantId", "1")
            .contentTypeHeader("application/json")
            .acceptHeader("application/json");

    /**
     * 一个站点的离线队列：orderNo 每次唯一，避免幂等跳过把落库路径测成空转。
     */
    private String batchBody() {
        String site = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        StringBuilder sb = new StringBuilder("{\"items\":[");
        for (int i = 0; i < BATCH_SIZE; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"opType\":\"PICKUP_VERIFY\",\"orderNo\":\"PERF3-").append(site)
                    .append('-').append(i).append("\",\"payload\":{}}");
        }
        return sb.append("]}").toString();
    }

    private final ScenarioBuilder offlineSync = scenario("弱网离线同步")
            .repeat(TIMES).on(
                    exec(http("POST /api/staff/outlet/offline-sync")
                            .post("/api/staff/outlet/offline-sync")
                            .body(StringBody(session -> batchBody()))
                            .check(status().is(200))
                            .check(jsonPath("$.code").is("0")))
            );

    {
        setUp(offlineSync.injectOpen(rampUsers(USERS).during(RAMP_SECONDS)).protocols(httpProtocol))
                .maxDuration(RAMP_SECONDS + 300);
    }
}
