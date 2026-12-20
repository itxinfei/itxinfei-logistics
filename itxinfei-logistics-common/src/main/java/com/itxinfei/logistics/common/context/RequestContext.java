package com.itxinfei.logistics.common.context;

import cn.dev33.satoken.stp.StpUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

@Slf4j
public class RequestContext {
    private static final String USER_ID = "userid";
    private static final String USER_NAME = "name";
    private static final String STATION_ID = "stationid";
    /** 网关注入的操作人主机构（sys_org.id）请求头，FEAT-022 组织行级隔离用 */
    public static final String ORG_ID = "orgid";

    private static HttpServletRequest getCurrentRequest() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) return null;
        return attrs.getRequest();
    }

    public static String getUserId() {
        HttpServletRequest request = getCurrentRequest();
        if (request == null) {
            return null;
        }
        String userid = request.getHeader(USER_ID);
        log.debug("获取上下文用户id：{}", userid);
        return userid;
    }

    /**
     * 获取当前操作人名称
     *
     * <p>网关（TokenContextFilter）在校验 JWT 后会把用户名写入 {@code name} 请求头并向下游透传，
     * 因此此处可直接从请求头读取真实操作人名称，避免把用户 ID 误写为名称。</p>
     *
     * @return 操作人名称；非 Web 上下文（如异步/定时任务）或缺少该头时返回 null
     */
    public static String getUserName() {
        HttpServletRequest request = getCurrentRequest();
        String username = request == null ? null : request.getHeader(USER_NAME);
        // 网关 ForwardSameTokenFilter 只注入 userid/tenantId，不注入 name 头（且 HTTP 头按 ISO-8859-1
        // 解码会损坏中文）；统一回退到 sa-token 共享 token-session 读取真实姓名
        if (username == null || username.trim().isEmpty()) {
            username = getSessionValue(USER_NAME);
        }
        log.debug("获取上下文用户名：{}", username);
        return username;
    }

    /**
     * 获取当前操作人岗位ID（stationId）
     *
     * <p>网关在校验 JWT 后会把岗位ID写入 {@code stationid} 请求头并向下游透传，
     * 可用于推导操作人类型（司机/快递员/管理员）。</p>
     *
     * @return 岗位ID；非 Web 上下文、缺少该头或格式非法时返回 null
     */
    public static Long getStationId() {
        HttpServletRequest request = getCurrentRequest();
        if (request == null) {
            return null;
        }
        String stationId = request.getHeader(STATION_ID);
        if (stationId == null || stationId.trim().isEmpty()) {
            // 同上：头缺失时回退 token-session（登录时由 auth 写入 stationId）
            stationId = getSessionValue(STATION_ID);
        }
        if (stationId == null || stationId.trim().isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(stationId);
        } catch (NumberFormatException e) {
            log.warn("解析岗位ID失败：{}", stationId);
            return null;
        }
    }

    /**
     * 获取当前操作人主机构ID（sys_org.id）。
     *
     * <p>FEAT-022 组织行级隔离：网关按 token-session 注入 {@code orgid} 请求头，Feign 出站透传同一头，
     * 下游服务据此得到「数据归属机构」；头缺失时回退共享 token-session（与 stationId 同范式）。</p>
     *
     * <p>注意这是<b>主机构</b>，不等于可见范围；可见范围（本机构+下级）由 auth 侧
     * {@code /internal/org/scope-org-ids} 计算，不要自行用主机构推导。</p>
     *
     * @return 主机构ID；非 Web 上下文、未登录或格式非法时返回 null（null 表示不做机构限制）
     */
    public static Long getOrgId() {
        HttpServletRequest request = getCurrentRequest();
        if (request == null) {
            return null;
        }
        String orgId = request.getHeader(ORG_ID);
        if (orgId == null || orgId.trim().isEmpty()) {
            // 网关注入失败（如直连服务）时回退 token-session，登录时由 auth 写入 orgId
            orgId = getSessionValue(ORG_ID);
        }
        if (orgId == null || orgId.trim().isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(orgId.trim());
        } catch (NumberFormatException e) {
            log.warn("解析机构ID失败：{}", orgId);
            return null;
        }
    }

    /**
     * 从 sa-token 共享 token-session 读取上下文值。
     *
     * <p>sa-token-core 在 common 中为 optional 依赖，未引入 starter 的调用方运行期无该容器，
     * 因此整体 try/catch(Throwable) 兜底返回 null，保证不影响原有请求头口径。</p>
     */
    private static String getSessionValue(String key) {
        try {
            Object value = StpUtil.getTokenSession().get(key);
            return value == null ? null : String.valueOf(value);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
