package perf;

import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.util.UUID;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.rampUsers;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

/**
 * 《110》§3.3 场景 2 的 dev 基线版：库存同步批量端点（写链路）。
 *
 * <p>链路：直连 auth 的 {@code POST /internal/outlet/stock/batch}（真实调用方是 oms 待发箱经 Feign 直连，
 * 不经网关，因此这里也不走网关）。每个请求带一批事件，测「单实例 + 单个 88 库」条件下批量端点能吃多少。</p>
 *
 * <p>为什么 delta 固定 -1 且目标网点库存已是 0：{@code UPDATE ... GREATEST(current_stock + delta, 0)}
 * 在此条件下每批都会真实执行行更新（行锁、WAL、update_time 全都真实），但库存值恒为 0，
 * 压测结束不需要回滚数据。若换成 +1 会持续抬高库存，压完必须手工复原，容易遗漏。</p>
 *
 * <p>已知边界：这是 dev 单机 + 单库的「单实例上限下界」，不是 §3.1 的 1000 次/秒验收结论。
 * 验收需要专用压测机 + 多实例 + 独立库。</p>
 *
 * <p>参数（-D 传入，全部有默认值）：</p>
 * <ul>
 *   <li>{@code perf.baseUrl} 默认 {@code http://127.0.0.1:9000}</li>
 *   <li>{@code perf.sameToken} 必填，Same-Token（头名 {@code SA-SAME-TOKEN}，取 Redis {@code token:var:same-token}）</li>
 *   <li>{@code perf.orgId} 目标网点 ID，默认 1001（库存须为 0，delta=-1 时值不变）</li>
 *   <li>{@code perf.batchSize} 每批事件条数，默认 10</li>
 *   <li>{@code perf.users} 并发用户数，默认 20</li>
 *   <li>{@code perf.rampSeconds} 爬坡秒数，默认 15</li>
 *   <li>{@code perf.durationSeconds} 每个用户持续秒数，默认 60</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public class StockSyncSimulation extends Simulation {

    private static final String BASE_URL = System.getProperty("perf.baseUrl", "http://127.0.0.1:9000");
    private static final String SAME_TOKEN = System.getProperty("perf.sameToken", "");
    private static final long ORG_ID = Long.parseLong(System.getProperty("perf.orgId", "1001"));
    private static final int BATCH_SIZE = Integer.parseInt(System.getProperty("perf.batchSize", "10"));
    private static final int USERS = Integer.parseInt(System.getProperty("perf.users", "20"));
    private static final int RAMP_SECONDS = Integer.parseInt(System.getProperty("perf.rampSeconds", "15"));
    private static final long DURATION_SECONDS = Long.parseLong(System.getProperty("perf.durationSeconds", "60"));

    private final HttpProtocolBuilder httpProtocol = http
            .baseUrl(BASE_URL)
            .header("SA-SAME-TOKEN", SAME_TOKEN)
            .header("tenantId", "1")
            .contentTypeHeader("application/json")
            .acceptHeader("application/json");

    /**
     * 拼一批事件：eventId 必须每次唯一（auth 侧按它做 Redis 幂等，重复事件会被当幂等命中跳过，
     * 那就测不到真实写入了）。
     *
     * <p>注意 body 是<b>顶层 JSON 数组</b>（接口签名 {@code @RequestBody List<OutletStockChangeItemDTO>}），
     * 不是 {@code {"items":[...]}}。2026-12-31 首跑就因为多包了一层，315183 次请求全部被
     * 「请求体缺失或格式错误」打回，报告里 KO=100%。</p>
     */
    private String batchBody() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < BATCH_SIZE; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"eventId\":\"").append(UUID.randomUUID().toString().replace("-", ""))
                    .append("\",\"orgId\":").append(ORG_ID)
                    .append(",\"delta\":-1}");
        }
        return sb.append("]").toString();
    }

    private final ScenarioBuilder stockBatch = scenario("库存同步批量变更")
            .during(DURATION_SECONDS)
            .on(
                    exec(http("POST /internal/outlet/stock/batch")
                            .post("/internal/outlet/stock/batch")
                            .body(StringBody(session -> batchBody()))
                            .check(status().is(200))
                            .check(jsonPath("$.code").is("0")))
            );

    {
        setUp(stockBatch.injectOpen(rampUsers(USERS).during(RAMP_SECONDS)).protocols(httpProtocol))
                .maxDuration(RAMP_SECONDS + DURATION_SECONDS + 60);
    }
}
