package com.itxinfei.logistics.common.operationlog;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.function.Predicate;

/**
 * 写请求操作日志拦截器骨架（2026-12-26 统一口径）。
 *
 * <p>各服务只需提供一个薄壳子类：声明 module 名，需要时覆写 {@link #queryAuditor()} 决定哪些 GET 也留痕
 * （如 user 的会员查询留痕白名单）。填充、脱敏、落库、静默吞错全部由基类 + {@link OperLogRecorder} 承担。</p>
 *
 * <p>注册路径仍由各服务的 WebMvcConfigurer 决定（{@code /**} 排除 /actuator、/internal、/error），
 * 与改造前一致，避免把注册差异也上收造成行为变化。</p>
 */
@Slf4j
public abstract class AbstractOperLogInterceptor implements HandlerInterceptor {

    protected static final Map<String, String> ACTION_BY_METHOD =
            Map.of("POST", "新增", "PUT", "修改", "DELETE", "删除");

    private static final String START_ATTR = "xf.operlog.start";

    protected final OperLogRecorder recorder;

    private final String module;

    protected AbstractOperLogInterceptor(OperLogRecorder recorder, String module) {
        this.recorder = recorder;
        this.module = module;
    }

    /** 模块名；默认取构造参数，子类如需按 URI 动态取值可覆写 */
    protected String module() {
        return module;
    }

    /**
     * GET 留痕判定：返回非 null 且命中才落「查询」日志；默认 null＝GET 一律不入审计。
     */
    protected Predicate<String> queryAuditor() {
        return null;
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        request.setAttribute(START_ATTR, System.currentTimeMillis());
        return true;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request,
                                @NonNull HttpServletResponse response,
                                @NonNull Object handler, Exception ex) {
        try {
            String method = request.getMethod().toUpperCase();
            String uri = request.getRequestURI();
            if (uri.startsWith("/internal/") || uri.startsWith("/actuator/") || uri.startsWith("/error")) {
                return;
            }
            String actionType;
            if (ACTION_BY_METHOD.containsKey(method)) {
                actionType = ACTION_BY_METHOD.get(method);
            } else if ("GET".equals(method)) {
                Predicate<String> auditor = queryAuditor();
                if (auditor == null || !auditor.test(uri)) {
                    return;
                }
                actionType = "查询";
            } else {
                return;
            }

            Long start = (Long) request.getAttribute(START_ATTR);
            SysOperationLog row = recorder.newRow(module(), actionType);
            recorder.fillRequest(row, request, start, ex, response.getStatus());
            recorder.save(row);
        } catch (Exception e) {
            log.warn("操作日志落库失败（不影响业务）: {}", e.getMessage());
        }
    }
}
