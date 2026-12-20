package com.itxinfei.logistics.common.mybatisplus;

import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.itxinfei.logistics.common.context.OrgScopeHolder;
import com.itxinfei.logistics.common.context.OrgScopeResolver;
import com.itxinfei.logistics.common.context.RequestContext;
import lombok.extern.slf4j.Slf4j;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.operators.conditional.AndExpression;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.select.FromItem;
import net.sf.jsqlparser.statement.select.Join;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FEAT-022 组织行级隔离（核心业务列表）。
 *
 * <p>按「表名 → 机构列」映射，给 SELECT 语句追加归属过滤：
 * {@code (机构列 IS NULL OR 机构列 IN (...))}。列为 NULL 视为未归属历史数据，放行（否则上线后老单据会突然不可见）。</p>
 *
 * <p>范围来源：请求头 orgid（网关按 token-session 注入）只是主机构，不能当可见范围；真正的可见范围
 * （本机构+全部下级）由 {@link OrgScopeResolver} 调 auth {@code /internal/org/scope-org-ids} 计算，
 * 每请求解析一次并缓存在 {@link OrgScopeHolder}。resolver 返回 null＝鉴权不可用，按不加条件放行并告警（fail-open）。</p>
 *
 * <p>只覆盖查询（列表/详情都走 SELECT）；UPDATE/DELETE 暂不拦截，属已知缺口。系统态线程（定时任务/MQ）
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
        DEFAULT_TABLE_COLUMNS = Map.copyOf(m);
    }

    private final OrgScopeResolver resolver;
    private final Map<String, String> tableColumns;

    public OrgScopeInnerInterceptor(OrgScopeResolver resolver) {
        this(resolver, DEFAULT_TABLE_COLUMNS);
    }

    public OrgScopeInnerInterceptor(OrgScopeResolver resolver, Map<String, String> tableColumns) {
        this.resolver = resolver;
        this.tableColumns = tableColumns;
    }

    @Override
    public void beforeQuery(Executor executor, MappedStatement ms, Object parameter,
                            RowBounds rowBounds, ResultHandler resultHandler, BoundSql boundSql) {
        if (resolver == null) {
            return;
        }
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
     * 判定并缓存本线程的数据范围；只做一次。
     */
    void ensureDecided() {
        if (OrgScopeHolder.decided()) {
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
            log.warn("组织数据范围解析失败，本次请求不做机构过滤（fail-open）: userId={}, err={}", userId, e.getMessage());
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
            log.warn("组织隔离跳过：SQL 解析失败, err={}", e.getMessage());
            return null;
        }
        if (!(select.getSelectBody() instanceof PlainSelect plain)) {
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
     * 收集 from + join 中命中映射的表：key=SQL 内可用限定名（别名优先），value=机构列。
     */
    private Map<String, String> collectTargets(PlainSelect plain) {
        Map<String, String> targets = new LinkedHashMap<>();
        collectTarget(plain.getFromItem(), targets);
        if (plain.getJoins() != null) {
            for (Join join : plain.getJoins()) {
                collectTarget(join.getRightItem(), targets);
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
