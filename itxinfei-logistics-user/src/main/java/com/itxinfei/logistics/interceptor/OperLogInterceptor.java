package com.itxinfei.logistics.interceptor;

import com.itxinfei.logistics.common.audit.AuditObjects;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.config.dynamic.PrivacyConfigKeys;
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
     * 因此必须能回答「谁在什么时间查过哪个会员」。前缀存 sys_config
     * （{@code privacy.audit.query.prefixes}，逗号分隔），后台可改、约 30 秒生效；
     * 未配置时回落到代码默认值，避免配置缺失导致留痕静默消失。</p>
     */
    private static final String QUERY_AUDIT_DEFAULT_PREFIXES =
            PrivacyConfigKeys.AUDIT_QUERY_PREFIXES_DEFAULT;

    private final DynamicConfigService config;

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
            boolean query = "GET".equals(method) && queryAudited(uri);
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

    /**
     * 判断 GET 是否命中查询留痕白名单：读 sys_config（逗号分隔前缀），空白配置视为未开启。
     */
    private boolean queryAudited(String uri) {
        String raw = config.get(PrivacyConfigKeys.AUDIT_QUERY_PREFIXES, QUERY_AUDIT_DEFAULT_PREFIXES);
        if (raw == null || raw.isBlank()) {
            return false;
        }
        for (String prefix : raw.split(",")) {
            String trimmed = prefix.trim();
            if (!trimmed.isEmpty() && uri.startsWith(trimmed)) {
                return true;
            }
        }
        return false;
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