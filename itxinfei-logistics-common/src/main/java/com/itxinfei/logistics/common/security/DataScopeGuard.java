package com.itxinfei.logistics.common.security;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.OwnershipAssert;
import com.itxinfei.logistics.common.utils.Result;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * 数据范围（水平越权）判定工具，C4 三层模型的第二层：资源归属。
 *
 * <p>第一层端级白名单由 {@code RequiredRoleInterceptor} 负责（端与角色集合绑定），
 * 第三层租户严格校验负责 tenantId；本类只回答「这条资源是不是当前登录用户本人的」。</p>
 *
 * <p>统一口径（2026-12-17 C4 §8 已拍板）：</p>
 * <ul>
 *   <li>归属不一致一律拒绝，返回 code=403（{@link OwnershipAssert#FORBIDDEN}），不静默放行、不回落；</li>
 *   <li>判定不了归属时从严拒绝（缺 businessId、无法解析归属链都算判定不了）；</li>
 *   <li>移动端角色码只此一处定义：ADMIN / DRIVER / COURIER / CUSTOMER。</li>
 * </ul>
 *
 * <p>这里只读取 sa-token 的 token-session 角色，不查库；端级白名单保证只有绑定的端能进来，
 * 因此 ADMIN 才可直接放行跨用户查询。</p>
 */
@Slf4j
public final class DataScopeGuard {

    /** 管理端角色：跨用户/跨机构查询的唯一放行口 */
    public static final String ADMIN = "ADMIN";

    /** 司机端角色（与 sys_role.code / 各 BFF required-roles 同口径，唯一来源） */
    public static final String DRIVER = "ROLE_DRIVER";

    /** 快递员端角色（同上） */
    public static final String COURIER = "ROLE_COURIER";

    /** 客户端角色（客户小程序，dev 库暂未分配，预留） */
    public static final String CUSTOMER = "CUSTOMER";

    /** 移动端角色有序清单（全仓唯一来源；顺序与 sys_role.code 口径一致），供配置校验与测试断言使用 */
    public static final List<String> MOBILE_ROLE_LIST = List.of(DRIVER, COURIER, CUSTOMER);

    /** 已知的移动端角色集合，由 {@link #MOBILE_ROLE_LIST} 派生 */
    public static final Set<String> MOBILE_ROLES = Set.copyOf(MOBILE_ROLE_LIST);

    /**
     * 逗号分隔的默认移动端角色，供配置占位符与文档引用（auth SEC-005 直接复用）。
     * 必须是编译期常量表达式（{@code @Value} 占位符拼接要求），不得改成方法调用。
     */
    public static final String DEFAULT_MOBILE_ROLES_CSV = DRIVER + "," + COURIER + "," + CUSTOMER;

    private DataScopeGuard() {
    }

    /**
     * 当前登录用户的角色集合（sa-token token-session，网关共享 session）。
     *
     * @return 角色码集合；未登录时抛 NotLoginException，由 sa-token 异常处理器转 401
     */
    public static Set<String> currentRoles() {
        return Collections.unmodifiableSet(Set.copyOf(StpUtil.getRoleList()));
    }

    /**
     * 当前登录用户是否持有指定角色。
     */
    public static boolean hasRole(String role) {
        return role != null && currentRoles().contains(role);
    }

    /**
     * 当前登录用户是否为管理端（ADMIN）。
     */
    public static boolean isAdmin() {
        return hasRole(ADMIN);
    }

    /**
     * 当前登录用户ID文本（HTTP userid 头，由网关注入）。
     */
    public static String currentUserId() {
        return RequestContext.getUserId();
    }

    /**
     * 归属一致返回 null（放行），否则返回 code=403 的 Result。
     * 与 {@link OwnershipAssert#checkEquals} 同口径，只是把当前用户取值收敛到这里。
     *
     * @param actualOwner 资源实际归属人
     * @param message     拒绝时的提示信息
     */
    public static Result checkOwner(String actualOwner, String message) {
        return OwnershipAssert.checkEquals(actualOwner, currentUserId(), message);
    }

    /**
     * 布尔型归属判定：allowed 为 true 返回 null（放行），否则返回 code=403 的 Result。
     *
     * @param allowed 判定结果（调用方需自行保证判定链完整，判定不了传 false）
     * @param message 拒绝时的提示信息
     */
    public static Result allowOr(boolean allowed, String message) {
        if (allowed) {
            return null;
        }
        log.warn("[越权拦截] 当前用户={}, 提示={}", currentUserId(), message);
        return Result.error(OwnershipAssert.FORBIDDEN, message);
    }

    /**
     * 直接构造 403 拒绝结果（用于「本端不提供该能力」这类非归属原因）。
     */
    public static Result deny(String message) {
        log.warn("[越权拦截] 当前用户={}, 提示={}", currentUserId(), message);
        return Result.error(OwnershipAssert.FORBIDDEN, message);
    }
}
