package com.itxinfei.logistics.interceptor;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.DTO.AuditLogDTO;
import com.itxinfei.logistics.feign.LogFeign;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 写请求操作日志拦截器（SYS-06 跨服务审计埋点）：POST/PUT/DELETE 经 Feign 上报
 * itxinfei-logistics-auth /internal/log 统一落 sys_operation_log（本服务为纯 BFF 无数据源）。
 * 操作人优先 token 会话账号（manager 有 sa-token），回退网关 userid 头。
 * 上报失败静默吞掉（fallback 只告警），绝不打断业务请求。
 *
 * <p>GET 仅两类关键动作入审计：①「查看明文」URI 以 {@code /plaintext} 结尾（会员身份证、承运商/车辆/司机证件等
 * reveal 端点）；②「导出」URI 以 {@code /export} 或 {@code -export} 结尾（KPI、决策日志、索赔、运费审批、
 * 对账单、承运商月结等）。打码字段的明文查看与数据导出都属敏感动作，必须按人留痕；
 * 其余 GET 不入审计，避免日志被打爆。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ManagerOperLogInterceptor implements HandlerInterceptor {

    private static final Map<String, String> ACTION_BY_METHOD =
            Map.of("POST", "新增", "PUT", "修改", "DELETE", "删除");

    private final LogFeign logFeign;

    /**
     * 审计上报专用守护线程池（R-web-mgr-svc-004）：上报走独立线程，auth 抖动/超时不占用
     * 写请求线程（原实现同步调 {@code logFeign.record}，auth 慢时每个 POST/PUT/DELETE 多等一个
     * Feign 超时窗口）。必须单线程且 daemon：进程退出时未发完的审计直接丢弃（审计可丢，业务不能拖）。
     * 操作人/Sa-Token 会话读取仍在请求线程内完成，异步段只发 DTO，不碰 ThreadLocal 上下文。
     */
    private static final ExecutorService AUDIT_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mgr-audit-report");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        request.setAttribute(ManagerOperLogInterceptor.class.getName() + ".start", System.currentTimeMillis());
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
            // GET 只有「查看明文」与「导出」入审计；写请求按方法归类
            String actionType;
            if ("GET".equals(method)) {
                if (uri.endsWith("/plaintext")) {
                    actionType = "查看明文";
                } else if (uri.endsWith("/export") || uri.endsWith("-export")) {
                    actionType = "导出";
                } else {
                    return;
                }
            } else {
                actionType = ACTION_BY_METHOD.get(method);
                if (actionType == null) {
                    return;
                }
            }

            Long start = (Long) request.getAttribute(ManagerOperLogInterceptor.class.getName() + ".start");
            AuditLogDTO dto = new AuditLogDTO();
            dto.setLogType("OPER");
            dto.setModule("manager");
            dto.setActionType(actionType);
            dto.setTitle("manager·" + actionType);
            dto.setRequestUri(uri);
            dto.setRequestMethod(method);
            dto.setIp(clientIp(request));
            fillOperator(dto, request);
            boolean failed = ex != null || response.getStatus() >= 400;
            dto.setStatus(failed ? 0 : 1);
            dto.setExecutionTime(start == null ? null
                    : (int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
            dto.setErrorMsg(ex != null && ex.getMessage() != null
                    ? ex.getMessage().substring(0, Math.min(500, ex.getMessage().length()))
                    : "");
            AUDIT_EXECUTOR.execute(() -> safeRecord(dto));
        } catch (Exception e) {
            log.warn("审计上报失败（不影响业务）: {}", e.getMessage());
        }
    }

    /** 异步上报：异常只告警，绝不回传请求线程 */
    private void safeRecord(AuditLogDTO dto) {
        try {
            logFeign.record(dto);
        } catch (Exception e) {
            log.warn("审计异步上报失败: {}", e.getMessage());
        }
    }

    /** 操作人：优先 Sa-Token 会话账号，回退网关 userid 头 */
    private void fillOperator(AuditLogDTO dto, HttpServletRequest request) {
        try {
            if (StpUtil.isLogin()) {
                dto.setOperatorId(StpUtil.getLoginIdAsLong());
                Object account = StpUtil.getTokenSession().get("account");
                if (account != null) {
                    dto.setOperatorName(String.valueOf(account));
                    return;
                }
            }
        } catch (Exception ignore) {
            // 无会话上下文
        }
        dto.setOperatorId(parseLong(request.getHeader("userid")));
        dto.setOperatorName("");
    }

    private Long parseLong(String s) {
        if (!StringUtils.hasText(s)) {
            return null;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String clientIp(HttpServletRequest request) {
        String[] headers = {"X-Real-IP", "X-Forwarded-For", "Proxy-Client-IP"};
        for (String header : headers) {
            String value = request.getHeader(header);
            if (StringUtils.hasText(value) && !"unknown".equalsIgnoreCase(value)) {
                int comma = value.indexOf(',');
                return comma > 0 ? value.substring(0, comma).trim() : value.trim();
            }
        }
        return request.getRemoteAddr();
    }
}
