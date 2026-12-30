package com.itxinfei.logistics.common.operationlog;

import com.itxinfei.logistics.common.audit.AuditObjects;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 操作日志统一写入组件（2026-12-26 六处直写收口为 one-stop）。
 *
 * <p>把原先散在五个拦截器里的重复逻辑集中：URI→objectType/objectId、IP、UA 三段、操作人、
 * 耗时与成败、异常截断、落库前脱敏、失败静默。各服务拦截器只做「module 名 + 是否需要 GET 留痕」的差异。</p>
 *
 * <p><b>region</b>：需要 IP 归属地库，全仓当前没有该能力（geo 只有百度路线/地理编码），
 * 本组件不凭空造数据，region 维持留空，等引入归属地能力时再补。</p>
 *
 * <p><b>mapper 可选</b>：纯 BFF 服务（如 web-manager）只构造日志行并经 Feign 转报 auth 落库，
 * 自身无数据源、不提供 SysOperationLogMapper bean；此时 {@link #save} 跳过落库而不是启动失败
 * （2026-12-30 修复：原构造器强制注入导致 web-manager 无法启动）。有数据源的服务行为不变。</p>
 */
@Slf4j
@Component
public class OperLogRecorder {

    /** 异常信息落库上限，超出截断（与 auth 既有口径一致） */
    private static final int ERROR_MAX_LEN = 500;

    /** 有数据源的服务由 MyBatis-Plus 自动注册；纯 BFF 服务无此 bean，跳过本地落库 */
    @Autowired(required = false)
    private SysOperationLogMapper logMapper;

    /**
     * 新建一行日志：只填 module / actionType / title / 类型 / 时间，其余由 {@link #fillRequest} 补齐。
     */
    public SysOperationLog newRow(String module, String actionType) {
        SysOperationLog row = new SysOperationLog();
        row.setLogType(SysOperationLog.TYPE_OPER);
        row.setModule(module);
        row.setActionType(actionType);
        row.setTitle(module + "·" + actionType);
        row.setCreateTime(java.time.LocalDateTime.now());
        return row;
    }

    /**
     * 从 HTTP 请求填充审计字段：对象定位、URI、方法、IP、UA、操作人、状态、异常、耗时。
     *
     * <p>操作人优先取请求上下文（网关 userid 头 + sa-token 会话姓名）；非 Web 线程调用时
     * {@link RequestContext} 返回 null，字段保持空，绝不抛异常。</p>
     */
    public void fillRequest(SysOperationLog row, HttpServletRequest request, Long start,
                            Exception ex, int responseStatus) {
        String uri = request.getRequestURI();
        String[] auditObject = AuditObjects.parse(uri);
        row.setObjectType(auditObject[0]);
        row.setObjectId(auditObject[1]);
        row.setRequestUri(uri);
        row.setRequestMethod(request.getMethod().toUpperCase());
        row.setIp(ClientIps.resolve(request));
        UserAgentParser.apply(row, request.getHeader("User-Agent"));
        row.setOperatorId(IdUtils.parseOrNull(RequestContext.getUserId()));
        String userName = RequestContext.getUserName();
        if (userName != null && !userName.isBlank()) {
            row.setOperatorName(userName);
        }
        boolean failed = ex != null || responseStatus >= 400;
        row.setStatus(failed ? 0 : 1);
        row.setErrorMsg(truncate(ex == null ? null : ex.getMessage()));
        row.setExecutionTime(start == null ? null
                : (int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start));
    }

    /**
     * 落库：补齐缺省值 + 统一脱敏 + 静默吞错（审计失败绝不打断业务，与既有口径一致）。
     */
    public void save(SysOperationLog row) {
        try {
            // 纯 BFF 服务无数据源（无 mapper bean）：日志行已由调用方转报 auth，这里跳过本地落库
            if (logMapper == null) {
                log.debug("当前服务未配置 SysOperationLogMapper，操作日志不落本地库");
                return;
            }
            if (row.getLogType() == null || row.getLogType().isBlank()) {
                row.setLogType(SysOperationLog.TYPE_OPER);
            }
            if (row.getCreateTime() == null) {
                row.setCreateTime(java.time.LocalDateTime.now());
            }
            // 《69》E2：日志禁止明文密码/验证码/token/手机号/身份证（mask 幂等，重复调用无副作用）
            row.setContent(SensitiveMasker.mask(row.getContent()));
            row.setRequestUri(SensitiveMasker.mask(row.getRequestUri()));
            row.setErrorMsg(SensitiveMasker.mask(row.getErrorMsg()));
            row.setBeforeValue(SensitiveMasker.mask(row.getBeforeValue()));
            row.setAfterValue(SensitiveMasker.mask(row.getAfterValue()));
            logMapper.insert(row);
        } catch (Exception e) {
            log.warn("操作日志落库失败（不影响业务）: {}", e.getMessage());
        }
    }

    private String truncate(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return s.length() > ERROR_MAX_LEN ? s.substring(0, ERROR_MAX_LEN) : s;
    }
}
