package com.itxinfei.logistics.common.context;

import java.util.List;

/**
 * FEAT-022：当前线程的组织数据范围（一次请求只解析一次，供 MyBatis-Plus 拦截器读取）。
 *
 * <p>三态由 {@link #effective()} 表达：{@code null}=不过滤（系统态线程／范围无法判定）；
 * 空列表=该用户无可见数据；非空列表=可见机构ID集合。</p>
 *
 * <p>线程结束前必须 {@link #clear()}，防止线程池复用导致的串号（参考租户上下文清理口径）。</p>
 */
public final class OrgScopeHolder {

    private static final ThreadLocal<Scope> HOLDER = new ThreadLocal<>();

    private OrgScopeHolder() {
    }

    /**
     * 标记「本次不做机构过滤」：系统态线程（定时任务/MQ/异步线程，无登录用户）或范围解析失败。
     */
    public static void markNoFilter() {
        HOLDER.set(new Scope(false, null));
    }

    /**
     * 写入解析结果。{@code ids} 为 null 视同不过滤（fail-open）。
     */
    public static void apply(List<Long> ids) {
        HOLDER.set(new Scope(true, ids == null ? null : List.copyOf(ids)));
    }

    /**
     * @return true 表示本线程已完成判定（无论结论是过滤还是放行）
     */
    public static boolean decided() {
        return HOLDER.get() != null;
    }

    /**
     * @return null=不过滤；空列表=无可见数据；非空=可见机构集合
     */
    public static List<Long> effective() {
        Scope scope = HOLDER.get();
        if (scope == null || !scope.filtered) {
            return null;
        }
        // filtered=true 但 ids=null 只可能来自 apply(null)，即「解析不可判定、按 fail-open 放行」。
        // 2027-01-01 修正：原先这里把 null 折成 List.of()，与 apply() 的 fail-open 约定相反，
        // 会让拦截器拼出「1 = 0」把列表/详情全部查空（OrgScopeResolverConfig 在 auth 不可达时
        // 就是返回 null）。空列表仍代表「确实无可见数据」，由 List.copyOf(空) 原样保留。
        return scope.ids;
    }

    public static void clear() {
        HOLDER.remove();
    }

    private record Scope(boolean filtered, List<Long> ids) {
    }
}
