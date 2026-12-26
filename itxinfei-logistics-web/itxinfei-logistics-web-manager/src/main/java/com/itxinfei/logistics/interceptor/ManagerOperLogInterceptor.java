package com.itxinfei.logistics.interceptor;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.DTO.AuditLogDTO;
import com.itxinfei.logistics.common.operationlog.OperLogRecorder;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.feign.LogFeign;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 写请求操作日志拦截器（SYS-06 跨服务审计埋点）：POST/PUT/DELETE 经 Feign 上报
 * itxinfei-logistics-auth /internal/log 统一落 sys_operation_log（本服务为纯 BFF 无数据源）。
 *
 * <p>2026-12-26：字段填充（IP / UA 三段 / 对象定位 / 操作人 / 耗时 / 成败 / 脱敏）统一复用 common
 * {@link OperLogRecorder}，与五处直写服务同口径；本模块保留的差异只有「异步上报」与
 * 「Sa-Token 登录态优先」的操作人取值。补齐 content/region/device/browser/os 五列，
 * 修复原先 Feign 通道（AuditLogDTO）缺列导致这几项恒为空的问题。</p>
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

    private final OperLogRecorder operLogRecorder;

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
            SysOperationLog row = operLogRecorder.newRow("manager", actionType);
            operLogRecorder.fillRequest(row, request, start, ex, response.getStatus());
            AuditLogDTO dto = toDto(row);
            fillOperator(dto, request);
            AUDIT_EXECUTOR.execute(() -> safeRecord(dto));
        } catch (Exception e) {
            log.warn("审计上报失败（不影响业务）: {}", e.getMessage());
        }
    }

    /** 实体行 → 上报 DTO：uri/content/errorMsg 统一脱敏后再过网（服务端仍会再脱敏一次，幂等） */
    private AuditLogDTO toDto(SysOperationLog row) {
        AuditLogDTO dto = new AuditLogDTO();
        dto.setLogType(row.getLogType());
        dto.setModule(row.getModule());
        dto.setActionType(row.getActionType());
        dto.setTitle(row.getTitle());
        dto.setObjectType(row.getObjectType());
        dto.setObjectId(row.getObjectId());
        dto.setRequestUri(SensitiveMasker.mask(row.getRequestUri()));
        dto.setRequestMethod(row.getRequestMethod());
        dto.setIp(row.getIp());
        dto.setStatus(row.getStatus());
        dto.setExecutionTime(row.getExecutionTime());
        dto.setErrorMsg(SensitiveMasker.mask(row.getErrorMsg()));
        dto.setContent(SensitiveMasker.mask(row.getContent()));
        dto.setRegion(row.getRegion());
        dto.setDevice(row.getDevice());
        dto.setBrowser(row.getBrowser());
        dto.setOs(row.getOs());
        return dto;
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
        dto.setOperatorId(IdUtils.parseOrNull(request.getHeader("userid")));
        dto.setOperatorName("");
    }
}
