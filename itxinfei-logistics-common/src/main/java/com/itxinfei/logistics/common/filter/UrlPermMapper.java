package com.itxinfei.logistics.common.filter;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * URL → 权限码推断器。
 *
 * <p>从请求的 HTTP method + URL path 推断出一个候选权限码（格式为 {@code module:action}），
 * 供 {@link PermissionCheckFilter} 做 Sa-Token 兜底校验使用。</p>
 *
 * <p><b>不访问数据库</b>：sys_menu 的 perm 已经由 StpInterfaceImpl 在登录态里取到了 token-session，
 * 这里只做 URL 模式 → perm 的规则匹配。这样 common 模块不需要反向依赖 auth 模块。</p>
 *
 * <p>匹配规则（优先级从上到下）：</p>
 * <pre>
 *   POST   .../create/... 或 .../add/... 或 .../save/...    → [module]:create
 *   PUT    .../update/... 或 .../edit/...                   → [module]:update
 *   DELETE .../delete/... 或 .../remove/...                 → [module]:delete
 *   GET    .../detail/... 或 .../info/...                   → [module]:detail
 *   GET    .../list/...   或 .../page/...                   → [module]:list
 *   GET    .../export/...                                    → [module]:export
 *   GET    .../stats/...  或 .../count/...                  → [module]:stats
 *   GET    .../download/...                                  → [module]:download
 * </pre>
 *
 * <p>module 取 URL 第一级 path segment：{@code /driver/list} → {@code driver}；
 * {@code /dispatch/load-plan/page} → {@code dispatch}。路径前面的网关前缀
 * （{@code /__bff/xxx/}、{@code /__svc/xxx/}、{@code /api/xxx/}）会先剥离。</p>
 */
@Component
public class UrlPermMapper {

    /** 从 URL 里提取模块前缀的正则（路径第一个 segment，忽略数字 ID）。 */
    private static final Pattern MODULE_PATTERN = Pattern.compile("^/?([a-zA-Z][a-zA-Z0-9_-]*)/");

    // ---- action 关键字（按 method 分组） ----
    private static final String[] CREATE_KEYS   = {"create", "add", "save", "submit"};
    private static final String[] UPDATE_KEYS   = {"update", "edit", "modify"};
    private static final String[] DELETE_KEYS   = {"delete", "remove", "del"};
    private static final String[] DETAIL_KEYS   = {"detail", "info", "get"};
    private static final String[] LIST_KEYS     = {"list", "page", "query", "search"};
    private static final String[] EXPORT_KEYS   = {"export"};
    private static final String[] STATS_KEYS    = {"stats", "count", "stat", "summary"};
    private static final String[] DOWNLOAD_KEYS  = {"download"};
    private static final String[] UPLOAD_KEYS   = {"upload", "import"};

    /**
     * 根据 HTTP method 和请求路径推断权限码。
     *
     * @param method HTTP method（大小写不敏感）
     * @param uri    请求路径（建议是 GatewayRoutingFilter 改写后的内部路径，
     *               但带 /api、/__bff、/__svc 前缀也能自动剥离）
     * @return 推断出的权限码（如 {@code driver:list}、{@code sys:user:create}）；
     *         如果路径里看不出模块或 action，返回 {@code null}。
     */
    public String resolve(String method, String uri) {
        if (method == null || uri == null) {
            return null;
        }
        String path = stripPrefixes(uri);
        String module = extractModule(path);
        if (module == null) {
            return null;
        }
        String action = inferAction(method.toUpperCase(), path);
        if (action == null) {
            return null;
        }
        return module + ":" + action;
    }

    // ---- 以下为内部工具 ----

    /** 剥离网关前缀 /api/xxx、/__bff/xxx、/__svc/xxx，得到业务路径。 */
    private String stripPrefixes(String uri) {
        String p = uri;
        // 去掉 /__bff/<bff-name>/ 或 /__svc/<svc-name>/
        if (p.startsWith("/__bff/") || p.startsWith("/__svc/")) {
            int idx = p.indexOf('/', 6);  // 跳过 /__bff/ 或 /__svc/
            if (idx > 0) {
                p = p.substring(idx);
            }
        } else if (p.startsWith("/api/")) {
            int idx = p.indexOf('/', 5);  // 跳过 /api/
            if (idx > 0) {
                p = p.substring(idx);
            }
        }
        // 去掉查询串
        int q = p.indexOf('?');
        if (q >= 0) {
            p = p.substring(0, q);
        }
        return p;
    }

    /** 从路径中提取模块（第一个非数字的 segment）。 */
    private String extractModule(String path) {
        Matcher m = MODULE_PATTERN.matcher(path);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    /** 根据 method + path 推断 action。 */
    private String inferAction(String method, String path) {
        switch (method) {
            case "POST":
                return matchKey(path, CREATE_KEYS, "create");
            case "PUT":
            case "PATCH":
                return matchKey(path, UPDATE_KEYS, "update");
            case "DELETE":
                return matchKey(path, DELETE_KEYS, "delete");
            case "GET":
            case "HEAD":
            case "OPTIONS":
                // GET 场景里多个 action 都可能出现，按优先级匹配
                String[] all = concat(LIST_KEYS, DETAIL_KEYS, EXPORT_KEYS, STATS_KEYS, DOWNLOAD_KEYS, UPLOAD_KEYS);
                return matchKey(path, all, null);
            default:
                return null;
        }
    }

    private String matchKey(String path, String[] keys, String fallback) {
        String lower = path.toLowerCase();
        for (String key : keys) {
            // 确保 key 是路径 segment 级别匹配（避免 /driver/create-xxx 或 /created-list 这种子串误命中）
            if (matchesSegment(lower, key)) {
                return key;
            }
        }
        return fallback;
    }

    /**
     * 判断 key 是否作为完整的路径 segment 出现在 path 中（前后是 '/' 或 path 边界）。
     *
     * <p>segment 形如 {@code carrier-list}、{@code load_plan_page} 时按 {@code -/_} 拆 token 做精确匹配；
     * <b>不退化到 {@code contains}</b>——原实现会让 {@code get} 命中 {@code budget}/{@code target}，
     * 使统计类接口被误判成「详情」权限码，导致越权校验口径错乱。</p>
     */
    private boolean matchesSegment(String path, String key) {
        String[] segs = path.split("/");
        for (String seg : segs) {
            if (seg.equals(key)) {
                return true;
            }
            for (String token : seg.split("[-_]")) {
                if (token.equals(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    @SafeVarargs
    private final String[] concat(String[]... arrays) {
        int len = 0;
        for (String[] a : arrays) {
            len += a.length;
        }
        String[] out = new String[len];
        int i = 0;
        for (String[] a : arrays) {
            for (String s : a) {
                out[i++] = s;
            }
        }
        return out;
    }
}
