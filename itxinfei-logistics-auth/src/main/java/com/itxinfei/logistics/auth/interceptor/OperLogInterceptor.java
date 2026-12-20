package com.itxinfei.logistics.auth.interceptor;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.common.ClientIps;
import com.itxinfei.logistics.auth.entity.SysOperationLog;
import com.itxinfei.logistics.auth.service.v1.LogService;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

/**
 * 写请求操作日志拦截器：对本服务管理端点的 POST/PUT/DELETE 自动落 OPER 日志
 * （SYS-06 审计口径；业务写操作落点在 web-manager 等服务，本拦截器只覆盖 itxinfei-logistics-auth 自身管理端点）。
 *
 * <p>路径口径：外部经网关访问 /api/v1/users 时 StripPrefix=2 会剥掉 /api/v1，
 * 到达本服务的 requestURI 实为 /users；旧契约 /api/auth/org 同理剥成 /org。
 * 故本拦截器在 SaTokenConfigure 中按 /** 注册（排除 /anno、/internal、/actuator），
 * 这里不得再以前缀 /api/v1/ 判定（2026-10-22 修复：旧写法导致系统管理写操作零审计）。</p>
 *
 * <p>导出（GET /logs/export）与敏感配置明文查看（GET /sys-config/{id}/plaintext）虽是 GET 也需留痕，
 * 由 URI 判定单独放行；其余 GET 不入审计。落库异常绝不打断业务请求。</p>
 *
 * <p>URI 落库前经 {@link SensitiveMasker} 脱敏：强制下线 DELETE /online/{token}
 * 等路径型 token 不得明文进审计表（2026-12-10 f5 修复）。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OperLogInterceptor implements HandlerInterceptor {

    private static final Map<String, String> ACTION_BY_METHOD =
            Map.of("POST", "新增", "PUT", "修改", "DELETE", "删除");

    private final LogService logService;

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        request.setAttribute(OperLogInterceptor.class.getName() + ".start", System.currentTimeMillis());
        return true;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request,
                                @NonNull HttpServletResponse response,
                                @NonNull Object handler, Exception ex) {
        try {
            String method = request.getMethod();
            String uri = request.getRequestURI();
            // GET 仅关键动作入审计：导出 /logs/export、敏感配置明文查看 /sys-config/{id}/plaintext
            boolean audited;
            String actionType;
            if ("GET".equalsIgnoreCase(method)) {
                if (uri.startsWith("/logs/export")) {
                    audited = true;
                    actionType = "导出";
                } else if (uri.matches("/sys-config/\\d+/plaintext")) {
                    audited = true;
                    actionType = "查看明文";
                } else {
                    audited = false;
                    actionType = null;
                }
            } else {
                audited = ACTION_BY_METHOD.containsKey(method.toUpperCase());
                actionType = ACTION_BY_METHOD.get(method.toUpperCase());
            }
            // 注册层已排除 /anno、/internal、/actuator；此处不再做 /api/v1 前缀判断
            // （网关已剥前缀，服务内 URI 为 /users、/org 等，加前缀判断会导致审计全部漏记）
            if (!audited) {
                return;
            }

            Long start = (Long) request.getAttribute(OperLogInterceptor.class.getName() + ".start");
            SysOperationLog row = new SysOperationLog();
            row.setLogType(SysOperationLog.TYPE_OPER);
            row.setModule(moduleOf(uri));
            row.setActionType(actionType);
            row.setTitle(row.getModule() + "·" + row.getActionType());
            // 对象类型/业务ID：从服务内 URI 推导（FEAT-023），供按单/按客户检索
            String[] auditObject = com.itxinfei.logistics.common.audit.AuditObjects.parse(uri);
            row.setObjectType(auditObject[0]);
            row.setObjectId(auditObject[1]);
            row.setRequestUri(SensitiveMasker.mask(uri));
            row.setRequestMethod(method.toUpperCase());
            row.setIp(ClientIps.resolve(request));
            fillUserAgent(row, request.getHeader("User-Agent"));
            fillOperator(row);
            boolean failed = ex != null || response.getStatus() >= 400;
            row.setStatus(failed ? 0 : 1);
            row.setErrorMsg(truncate(ex != null ? ex.getMessage() : ""));
            row.setExecutionTime(start == null ? null
                    : (int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
            logService.record(row);
        } catch (Exception e) {
            log.warn("操作日志落库失败（不影响业务）: {}", e.getMessage());
        }
    }

    /** 操作人取当前登录态；登录前请求（理论不存在，防御）置空 */
    private void fillOperator(SysOperationLog row) {
        try {
            if (StpUtil.isLogin()) {
                row.setOperatorId(StpUtil.getLoginIdAsLong());
                Object account = StpUtil.getTokenSession().get("account");
                if (account != null) {
                    row.setOperatorName(String.valueOf(account));
                }
            }
        } catch (Exception ignore) {
            // 无会话上下文，留空
        }
    }

    private void fillUserAgent(SysOperationLog row, String ua) {
        if (!StringUtils.hasText(ua)) {
            return;
        }
        String lower = ua.toLowerCase();
        if (lower.contains("mobile") || lower.contains("android") || lower.contains("iphone")) {
            row.setDevice("Mobile");
        } else if (lower.contains("windows") || lower.contains("macintosh") || lower.contains("linux")) {
            row.setDevice("PC");
        }
        if (lower.contains("edg/")) {
            row.setBrowser("Edge");
        } else if (lower.contains("chrome/") && !lower.contains("edg/")) {
            row.setBrowser("Chrome");
        } else if (lower.contains("firefox/")) {
            row.setBrowser("Firefox");
        } else if (lower.contains("safari/") && !lower.contains("chrome")) {
            row.setBrowser("Safari");
        }
        if (lower.contains("windows")) {
            row.setOs("Windows");
        } else if (lower.contains("mac os")) {
            row.setOs("macOS");
        } else if (lower.contains("android")) {
            row.setOs("Android");
        } else if (lower.contains("iphone") || lower.contains("ipad")) {
            row.setOs("iOS");
        }
    }

    /**
     * 模块名取服务内 URI 首段，如 /users → users、/tenant-plans/{id}/menus → tenant-plans。
     * 网关已剥 /api/v1、/api/auth 前缀，不能再按固定下标取段。
     */
    private String moduleOf(String uri) {
        String[] parts = uri.split("/");
        return parts.length > 1 ? parts[1] : uri;
    }

    private String truncate(String s) {
        if (!StringUtils.hasText(s)) {
            return "";
        }
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
