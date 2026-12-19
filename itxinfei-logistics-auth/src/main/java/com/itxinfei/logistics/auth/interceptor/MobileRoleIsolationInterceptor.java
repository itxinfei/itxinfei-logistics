package com.itxinfei.logistics.auth.interceptor;

import cn.dev33.satoken.exception.NotRoleException;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.security.DataScopeGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 移动端角色隔离（SEC-005）：只持有移动端角色（司机 / 快递员 / 客户）的 token 不得访问管理端接口。
 *
 * <p><b>背景</b>：登录签发只区分「是否登录」，管理端与移动端共用 itxinfei-logistics-auth 的 token。
 * 菜单管理类接口多数靠 {@code @SaCheckPermission} 拦住无权限码的移动端角色，但 {@code /menus/routes}
 * 只要求登录态，移动端 token 调用会返回 200，属于越权探测面。</p>
 *
 * <p><b>口径</b>：判定看 token 对应的角色集合（sys_user_role → sys_role.code，经 StpInterfaceImpl）：
 * 集合为空，或全部落在移动端角色集合 {@code xinfei.auth.mobile-roles}
 * （默认 ROLE_DRIVER, ROLE_COURIER, CUSTOMER）内 → 拒绝；只要还持有任一非移动端角色（如 ADMIN、
 * OPS_DISPATCHER、司机兼管理员）→ 放行，交给原有权限注解继续校验。</p>
 *
 * <p><b>拒绝方式</b>：抛 {@link NotRoleException}，由 auth 的 V1ExceptionHandler 统一转成
 * HTTP 403 + {@code {"code":"A0301","msg":"权限不足"}}，与 {@code @SaCheckRole} 失败同口径。</p>
 */
@Slf4j
public class MobileRoleIsolationInterceptor implements HandlerInterceptor {

    /**
     * 默认移动端角色（逗号分隔），可经 {@code xinfei.auth.mobile-roles} 覆盖。
     * 唯一来源为 common 的 {@link DataScopeGuard#DEFAULT_MOBILE_ROLES_CSV}，此处只引用不复制，避免两套口径漂移。
     */
    public static final String DEFAULT_MOBILE_ROLES = DataScopeGuard.DEFAULT_MOBILE_ROLES_CSV;

    private final Set<String> mobileRoles;

    public MobileRoleIsolationInterceptor(String mobileRoles) {
        this.mobileRoles = parseRoles(mobileRoles);
    }

    /**
     * 解析移动端角色清单：逗号分隔、去空白、转大写；配置缺失/空白时回落默认清单。
     */
    public static Set<String> parseRoles(String raw) {
        String source = (raw == null || raw.isBlank()) ? DEFAULT_MOBILE_ROLES : raw;
        Set<String> roles = new LinkedHashSet<>();
        for (String part : source.split(",")) {
            String role = part == null ? "" : part.trim().toUpperCase(Locale.ROOT);
            if (!role.isEmpty()) {
                roles.add(role);
            }
        }
        if (roles.isEmpty()) {
            for (String part : DEFAULT_MOBILE_ROLES.split(",")) {
                roles.add(part.trim().toUpperCase(Locale.ROOT));
            }
        }
        return roles;
    }

    /**
     * 是否为「纯移动端身份」：角色集合为空，或每个有效角色都是移动端角色。
     * 大小写不敏感；null/空白角色忽略。
     */
    public static boolean isMobileOnly(List<String> userRoles, Set<String> mobileRoles) {
        if (userRoles == null || userRoles.isEmpty()) {
            return true;
        }
        for (String role : userRoles) {
            if (role == null) {
                continue;
            }
            String normalized = role.trim().toUpperCase(Locale.ROOT);
            if (normalized.isEmpty()) {
                continue;
            }
            if (mobileRoles == null || !mobileRoles.contains(normalized)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        List<String> roles;
        try {
            roles = StpUtil.getRoleList();
        } catch (Exception e) {
            // 读角色异常（会话损坏/库抖动）按无角色处理，宁可 403 也不放行
            log.warn("[移动端角色隔离] 读取当前用户角色失败，按拒绝处理: uri={}, 原因={}",
                    request.getRequestURI(), e.getMessage());
            roles = Collections.emptyList();
        }
        if (isMobileOnly(roles, mobileRoles)) {
            log.warn("[移动端角色隔离] 拒绝移动端身份访问管理端接口: uri={}, loginId={}, roles={}",
                    request.getRequestURI(), StpUtil.getLoginIdDefaultNull(), roles);
            throw new NotRoleException("ADMIN");
        }
        return true;
    }
}
