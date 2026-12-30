package com.itxinfei.logistics.common.mybatisplus;

import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.itxinfei.logistics.common.context.OrgScopeHolder;
import com.itxinfei.logistics.common.context.OrgScopeResolver;
import com.itxinfei.logistics.common.context.RequestContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import lombok.extern.slf4j.Slf4j;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.delete.Delete;
import net.sf.jsqlparser.statement.select.FromItem;
import net.sf.jsqlparser.statement.select.Join;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.update.Update;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;

import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * FEAT-022 组织行级隔离（核心业务列表）。
 *
 * <p>按「表名 → 机构列」映射，给 SELECT 语句追加归属过滤：
 * {@code (机构列 IS NULL OR 机构列 IN (...))}。列为 NULL 视为未归属历史数据，放行（否则上线后老单据会突然不可见）。</p>
 *
 * <p>范围来源：请求头 orgid（网关按 token-session 注入）只是主机构，不能当可见范围；真正的可见范围
 * （本机构+全部下级）由 {@link OrgScopeResolver} 调 auth {@code /internal/org/scope-org-ids} 计算，
 * 每请求解析一次并缓存在 {@link OrgScopeHolder}。resolver 不可用时的降级策略可配：
 * 默认 {@code privacy.orgscope.fail-policy=open}（不加条件放行并计数告警，可用性优先），
 * 后台改成 {@code strict} 后同类情况直接抛异常拦住请求（越权优先，安全应急用），约 30 秒全网生效。</p>
 *
 * <p>查询与写操作同口径：SELECT 在 {@code beforeQuery} 改写；UPDATE/DELETE 走 {@code beforePrepare}
 * （MyBatis-Plus 官方对写语句的改写阶段，只有这里能拿到最终 BoundSql），同样追加机构条件，
 * 防止「看得见改不了」之外的另一半缺口——跨机构改删他人单据。系统态线程（定时任务/MQ）
 * 没有登录用户，一律不过滤。</p>
 */
@Slf4j
public class OrgScopeInnerInterceptor implements InnerInterceptor {

    /**
     * 表名 → 机构归属列。FEAT-022 本期只覆盖核心业务列表相关表。
     */
    public static final Map<String, String> DEFAULT_TABLE_COLUMNS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        // oms：订单归属机构（下单/接单机构）
        m.put("oms_order", "current_org_id");
        // work：运输任务/司机任务/配载方案以起始机构归属
        m.put("work_task_transport", "start_org_id");
        m.put("work_driver_job", "start_org_id");
        m.put("work_load_plan", "start_org_id");
        // work：揽收调度任务自带机构
        m.put("work_pickup_dispatch_task", "org_id");
        // 注意：work_task_cost / work_handover_order 故意不在此列。
        // 原注释称「DDL 确认这两张表有 start_org_id」有误（information_schema 实测）：
        // work_task_cost 无任何机构列；work_handover_order 只有 from_org_id / to_org_id。
        // 若照原样注入 start_org_id，分页 SQL 会因 Unknown column 直接报错（RPT-01 成本页 500）。
        // 两表的机构隔离口径需另立决策（成本挂趟次还是挂订单；交接单涉交/接双方机构），
        // 属 FEAT-022 单列过滤范围之外，本拦截器不做兜底猜测。
        DEFAULT_TABLE_COLUMNS = Map.copyOf(m);
    }

    private static final AtomicBoolean RESOLVER_MISSING_WARNED = new AtomicBoolean(false);

    /**
     * fail-open 计数（2026-12-24 登记项）：放行次数进 {@code /actuator/prometheus}，
     * 名字 {@code xf_orgscope_failopen_total}，标签 reason 区分 resolver 缺失 / 解析异常；
     * SQL 解析跳过单独记 {@code xf_orgscope_sql_parse_skip_total}。
     * 指标只反映「放过多少次」，不拦流量——放行本身仍是可用性优先的既有决策。
     */
    private static final Counter FAIL_OPEN_RESOLVER_MISSING =
            Metrics.counter("xf.orgscope.failopen", "reason", "resolver_missing");
    private static final Counter FAIL_OPEN_RESOLVE_ERROR =
            Metrics.counter("xf.orgscope.failopen", "reason", "resolve_error");
    private static final Counter FAIL_OPEN_SQL_PARSE_SKIP =
            Metrics.counter("xf.orgscope.sqlparse.skip");

    /** 每累计这么多次再重复告警一次，避免高频 SQL 把日志刷满（首错必打）。 */
    private static final long WARN_INTERVAL = 100L;

    private final OrgScopeResolver resolver;
    private final Map<String, String> tableColumns;

    /**
     * 严格模式开关（2026-12-24）：sys_config {@code privacy.orgscope.fail-policy=strict} 时为 true。
     * 每次判定读一次（{@link DynamicConfigService} 自带 30s TTL），保证后台改键后约 30 秒全网生效。
     */
    private final java.util.function.BooleanSupplier strictMode;

    public OrgScopeInnerInterceptor(OrgScopeResolver resolver) {
        this(resolver, DEFAULT_TABLE_COLUMNS);
    }

    public OrgScopeInnerInterceptor(OrgScopeResolver resolver, Map<String, String> tableColumns) {
        this(resolver, tableColumns, () -> false);
    }

    public OrgScopeInnerInterceptor(OrgScopeResolver resolver, Map<String, String> tableColumns,
                                     java.util.function.BooleanSupplier strictMode) {
        this.resolver = resolver;
        this.tableColumns = tableColumns;
        this.strictMode = strictMode == null ? () -> false : strictMode;
    }

    @Override
    public void beforeQuery(Executor executor, MappedStatement ms, Object parameter,
                            RowBounds rowBounds, ResultHandler resultHandler, BoundSql boundSql) {
        ensureDecided();
        List<Long> orgIds = OrgScopeHolder.effective();
        // null＝不过滤（系统态或范围无法判定）
        if (orgIds == null) {
            return;
        }
        String sql = PluginUtils.mpBoundSql(boundSql).sql();
        String rewritten = rewrite(sql, orgIds);
        if (rewritten != null && !rewritten.equals(sql)) {
            PluginUtils.mpBoundSql(boundSql).sql(rewritten);
        }
    }

    /**
     * 写操作的机构隔离：UPDATE/DELETE 命中映射表时追加同一机构条件（口径同 SELECT）。
     *
     * <p>走 {@code beforePrepare} 是 MyBatis-Plus 官方对写语句的改写方式（见 TenantLineInnerInterceptor）——
     * Executor 层拿不到最终 BoundSql，只有该阶段能改。INSERT 不处理：新增行的机构归属由业务代码写入。</p>
     */
    @Override
    public void beforePrepare(StatementHandler sh, Connection connection, Integer transactionTimeout) {
        ensureDecided();
        List<Long> orgIds = OrgScopeHolder.effective();
        // null＝不过滤（系统态或范围无法判定）
        if (orgIds == null) {
            return;
        }
        PluginUtils.MPStatementHandler mpSh = PluginUtils.mpStatementHandler(sh);
        String sql = mpSh.mPBoundSql().sql();
        String rewritten = rewriteWrite(sql, orgIds);
        if (rewritten != null && !rewritten.equals(sql)) {
            mpSh.mPBoundSql().sql(rewritten);
        }
    }

    /**
     * 判定并缓存本线程的数据范围；只做一次。
     */
    void ensureDecided() {
        if (OrgScopeHolder.decided()) {
            return;
        }
        if (resolver == null) {
            // 装配缺失：计数 + 只告警一次避免每请求刷屏；严格模式直接拦住请求
            FAIL_OPEN_RESOLVER_MISSING.increment();
            if (RESOLVER_MISSING_WARNED.compareAndSet(false, true)) {
                log.warn("组织隔离未启用：OrgScopeResolver 缺失，当前策略 {}，已累计 {} 次",
                        strictMode.getAsBoolean() ? "strict" : "open（不做机构过滤）",
                        (long) FAIL_OPEN_RESOLVER_MISSING.count());
            }
            if (strictMode.getAsBoolean()) {
                throw new IllegalStateException("组织数据范围解析不可用（strict 策略，拒绝放行）");
            }
            OrgScopeHolder.markNoFilter();
            return;
        }
        Long userId = parseUserId(RequestContext.getUserId());
        // 系统态（定时任务/MQ/异步线程）无登录用户：不过滤
        if (userId == null) {
            OrgScopeHolder.markNoFilter();
            return;
        }
        try {
            OrgScopeHolder.apply(resolver.resolve(userId));
        } catch (Exception e) {
            FAIL_OPEN_RESOLVE_ERROR.increment();
            long times = (long) FAIL_OPEN_RESOLVE_ERROR.count();
            if (times == 1L || times % WARN_INTERVAL == 0L) {
                log.warn("组织数据范围解析失败，累计 {} 次，当前策略 {}: userId={}, err={}",
                        times, strictMode.getAsBoolean() ? "strict" : "open（本次不做机构过滤）",
                        userId, e.getMessage());
            }
            if (strictMode.getAsBoolean()) {
                throw new IllegalStateException("组织数据范围解析失败（strict 策略，拒绝放行）", e);
            }
            OrgScopeHolder.markNoFilter();
        }
    }

    private Long parseUserId(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.trim());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 改写 SQL：给命中映射的表追加机构条件。解析失败或无命中表时返回 null（保持原样，不影响业务）。
     */
    String rewrite(String sql, List<Long> orgIds) {
        Select select;
        try {
            select = (Select) CCJSqlParserUtil.parse(sql);
        } catch (JSQLParserException e) {
            FAIL_OPEN_SQL_PARSE_SKIP.increment();
            long times = (long) FAIL_OPEN_SQL_PARSE_SKIP.count();
            if (times == 1L || times % WARN_INTERVAL == 0L) {
                log.warn("组织隔离跳过：SQL 解析失败（本次未加机构条件），累计 {} 次，策略 {}，err={}",
                        times, strictMode.getAsBoolean() ? "strict" : "open", e.getMessage());
            }
            if (strictMode.getAsBoolean()) {
                throw new IllegalStateException("组织隔离 SQL 解析失败（strict 策略，拒绝放行）", e);
            }
            return null;
        }
        // 新 API：SetOperationList（UNION 等）时 getPlainSelect() 返回 null，语义同旧版
        PlainSelect plain = select.getPlainSelect();
        if (plain == null) {
            return null;
        }
        Map<String, String> targets = collectTargets(plain);
        if (targets.isEmpty()) {
            return null;
        }
        Expression where = plain.getWhere();
        for (Map.Entry<String, String> target : targets.entrySet()) {
            Expression condition = buildCondition(target.getKey(), target.getValue(), orgIds);
            where = where == null ? condition : new AndExpression(where, condition);
        }
        plain.setWhere(where);
        return select.toString();
    }

    /**
     * 改写 UPDATE / DELETE：给命中映射的表追加机构条件；无 WHERE 时直接作为 WHERE。
     *
     * <p>解析失败或无命中表返回 null（保持原样，不影响业务）。INSERT 不在处理范围。</p>
     */
    String rewriteWrite(String sql, List<Long> orgIds) {
        try {
            net.sf.jsqlparser.statement.Statement stmt = CCJSqlParserUtil.parse(sql);
            if (stmt instanceof Update update) {
                Table table = update.getTable();
                String column = tableColumns.get(unquote(table.getName()));
                if (column == null) {
                    return null;
                }
                update.setWhere(appendCondition(update.getWhere(), buildCondition(qualifierOf(table), column, orgIds)));
                return update.toString();
            }
            if (stmt instanceof Delete delete) {
                Table table = delete.getTable();
                String column = tableColumns.get(unquote(table.getName()));
                if (column == null) {
                    return null;
                }
                delete.setWhere(appendCondition(delete.getWhere(), buildCondition(qualifierOf(table), column, orgIds)));
                return delete.toString();
            }
        } catch (JSQLParserException e) {
            FAIL_OPEN_SQL_PARSE_SKIP.increment();
            long times = (long) FAIL_OPEN_SQL_PARSE_SKIP.count();
            if (times == 1L || times % WARN_INTERVAL == 0L) {
                log.warn("组织隔离跳过：写操作 SQL 解析失败（本次未加机构条件），累计 {} 次，策略 {}，err={}",
                        times, strictMode.getAsBoolean() ? "strict" : "open", e.getMessage());
            }
            if (strictMode.getAsBoolean()) {
                throw new IllegalStateException("组织隔离写操作 SQL 解析失败（strict 策略，拒绝放行）", e);
            }
        }
        return null;
    }

    /** 原 WHERE 为空则直接用条件；否则 AND 追加。 */
    private Expression appendCondition(Expression where, Expression condition) {
        return where == null ? condition : new AndExpression(where, condition);
    }

    /** SQL 内可用的表限定名：别名优先。 */
    private String qualifierOf(Table table) {
        return table.getAlias() != null ? table.getAlias().getName() : unquote(table.getName());
    }

    /**
     * 收集 from + join 中命中映射的表：key=SQL 内可用限定名（别名优先），value=机构列。
     */
    private Map<String, String> collectTargets(PlainSelect plain) {
        Map<String, String> targets = new LinkedHashMap<>();
        collectTarget(plain.getFromItem(), targets);
        if (plain.getJoins() != null) {
            for (Join join : plain.getJoins()) {
                collectTarget(join.getFromItem(), targets);
            }
        }
        return targets;
    }

    private void collectTarget(FromItem item, Map<String, String> targets) {
        if (!(item instanceof Table table)) {
            // 子查询/值列表：不改写，交给其内部各自的 from 处理
            return;
        }
        String tableColumn = tableColumns.get(unquote(table.getName()));
        if (tableColumn == null) {
            return;
        }
        String qualifier = table.getAlias() != null ? table.getAlias().getName() : unquote(table.getName());
        targets.put(qualifier, tableColumn);
    }

    /**
     * 生成单表条件：{@code (q.col IS NULL OR q.col IN (...))}；范围为空则恒假。
     *
     * <p>条件文本只由白名单映射的表/列名与 Long 型机构ID拼成，无外部输入注入面，
     * 统一交给 jsqlparser 解析成表达式，避免各版本条件类构造 API 差异。</p>
     */
    private Expression buildCondition(String qualifier, String column, List<Long> orgIds) {
        if (orgIds.isEmpty()) {
            // 无可见机构：等价 1=0，保证查不到任何行
            return parseConstant("1 = 0");
        }
        String qualified = qualifier + "." + column;
        String values = orgIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", "));
        return parseConstant("(" + qualified + " IS NULL OR " + qualified + " IN (" + values + "))");
    }

    private Expression parseConstant(String text) {
        try {
            return CCJSqlParserUtil.parseCondExpression(text);
        } catch (JSQLParserException e) {
            throw new IllegalStateException("组织隔离条件解析失败: " + text, e);
        }
    }

    private String unquote(String name) {
        if (name == null) {
            return null;
        }
        String s = name.trim();
        if (s.length() >= 2 && s.startsWith("`") && s.endsWith("`")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }
}
