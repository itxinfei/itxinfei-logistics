package com.itxinfei.logistics.common.satoken;

import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import java.util.Set;

/**
 * 端级白名单 fail-fast 守卫（C4 Step 1，2026-12-17 拍板口径）。
 *
 * <p><b>解决什么问题</b>：{@link RequiredRoleInterceptor} 靠 {@code xinfei.auth.required-roles}
 * 这个配置决定装不装配——键缺失时它<b>静默不注册</b>，于是「以为白名单已配上，实际端上没有任何角色校验」，
 * 这是权限体系最危险的失效模式（不报错、不告警、流量照过）。
 *
 * <p><b>做法</b>：端自己用 {@code xinfei.auth.end-kind} 显式声明身份（manager / driver / courier /
 * customer），守卫在启动期校验两件事：端名必须是已知值（防拼错成静默无效），且
 * {@code xinfei.auth.required-roles} 非空。任一不满足直接抛异常拒绝启动——宁可在部署时炸，
 * 也不要在运行时裸奔。
 *
 * <p><b>为什么不用「缺配置即失败」的通用条件</b>：itxinfei-logistics-common 被 20+ 模块依赖，
 * 绝大多数领域服务本就不做端级鉴权；只有显式声明了 {@code xinfei.auth.end-kind} 的端才受本守卫约束。
 */
public final class EndWhitelistGuard {

    /** 允许声明的端身份，与四个 BFF 一一对应（见 itxinfei-logistics-web-*） */
    public static final Set<String> KNOWN_ENDS = Set.of("manager", "driver", "courier", "customer");

    public static final String END_KIND_KEY = "xinfei.auth.end-kind";

    public static final String REQUIRED_ROLES_KEY = "xinfei.auth.required-roles";

    private EndWhitelistGuard() {
    }

    /**
     * 按环境变量校验（Spring 启动路径）。
     */
    public static void validate(Environment environment) {
        String endKind = environment.getProperty(END_KIND_KEY);
        if (!StringUtils.hasText(endKind)) {
            // 未声明端身份的服务不受本守卫约束
            return;
        }
        validate(endKind, environment.getProperty(REQUIRED_ROLES_KEY));
    }

    /**
     * 按显式入参校验（单测路径）。
     *
     * @param endKind       端身份，必须是 {@link #KNOWN_ENDS} 之一
     * @param requiredRoles 逗号分隔的端级白名单，必须非空
     * @throws IllegalStateException 端名未知或白名单为空
     */
    public static void validate(String endKind, String requiredRoles) {
        if (!StringUtils.hasText(endKind)) {
            throw new IllegalStateException(
                    "[C4] " + END_KIND_KEY + " 不得为空（可选值：" + KNOWN_ENDS + "）");
        }
        if (!KNOWN_ENDS.contains(endKind)) {
            throw new IllegalStateException(
                    "[C4] " + END_KIND_KEY + "=" + endKind + " 不是已知端身份（可选值：" + KNOWN_ENDS + "）");
        }
        if (!StringUtils.hasText(requiredRoles)) {
            throw new IllegalStateException("[C4] 端 " + endKind + " 已声明 " + END_KIND_KEY
                    + "，但未配置 " + REQUIRED_ROLES_KEY + "，端级白名单会静默失效，拒绝启动");
        }
    }
}
