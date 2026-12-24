package com.itxinfei.logistics.interceptor;

import com.itxinfei.logistics.common.audit.AuditObjects;
import com.itxinfei.logistics.entity.SysOperationLog;
import com.itxinfei.logistics.mapper.SysOperationLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.Map;

/**
 * 写请求操作日志拦截器（SYS-06 跨服务审计埋点 / FEAT-023）：
 * 对 POST/PUT/DELETE 自动落 OPER 日志到本服务库 sys_operation_log，
 * 对象类型/业务ID 由 URI 推导；变更前后值留给显式埋点填写。
 * 无 sa-token 依赖，操作人取网关注入的 userid 头；落库失败绝不打断业务请求。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OperLogInterceptor implements HandlerInterceptor {

    private static final Map<String, String> ACTION_BY_METHOD =
            Map.of("POST", "新增", "PUT", "修改", "DELETE", "删除");

    /**
     * 查询留痕白名单（R-user-006）：命中前缀的 GET 也落一条「查询」日志。
     *
     * <p>会员管理端 page/detail 会返回明文证件号与手机号（2026-12-24 拍板：不脱敏），
     * 因此必须能回答「谁在什么时间查过哪个会员」。只在白名单内开启，避免列表类接口刷表。</p>
     */
    private static final List<String> QUERY_AUDIT_PREFIXES = List.of("/member/detail/", "/member/page");

    private final SysOperationLogMapper logMapper;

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
            String method = request.getMethod().toUpperCase();
            String uri = request.getRequestURI();
            boolean write = ACTION_BY_METHOD.containsKey(method);
            boolean query = "GET".equals(method)
                    && QUERY_AUDIT_PREFIXES.stream().anyMatch(uri::startsWith);
            if ((!write && !query) || uri.startsWith("/internal/")
                    || uri.startsWith("/actuator/")) {
                return;
            }

            Long start = (Long) request.getAttribute(OperLogInterceptor.class.getName() + ".start");
            String[] auditObject = AuditObjects.parse(uri);
            SysOperationLog row = new SysOperationLog();
            row.setLogType(SysOperationLog.TYPE_OPER);
            row.setModule("user");
            row.setActionType(write ? ACTION_BY_METHOD.get(method) : "查询");
            row.setTitle("user·" + row.getActionType());
            row.setObjectType(auditObject[0]);
            row.setObjectId(auditObject[1]);
            row.setRequestUri(uri);
            row.setRequestMethod(method);
            row.setIp(clientIp(request));
            row.setOperatorId(parseLong(request.getHeader("userid")));
            row.setOperatorName("");
            boolean failed = ex != null || response.getStatus() >= 400;
            row.setStatus(failed ? 0 : 1);
            row.setErrorMsg(ex != null && ex.getMessage() != null
                    ? ex.getMessage().substring(0, Math.min(500, ex.getMessage().length()))
                    : "");
            row.setExecutionTime(start == null ? null
                    : (int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
            if (row.getCreateTime() == null) {
                row.setCreateTime(java.time.LocalDateTime.now());
            }
            logMapper.insert(row);
        } catch (Exception e) {
            log.warn("操作日志落库失败（不影响业务）: {}", e.getMessage());
        }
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