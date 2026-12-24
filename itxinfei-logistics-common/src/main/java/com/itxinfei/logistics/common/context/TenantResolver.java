package com.itxinfei.logistics.common.context;

import com.itxinfei.logistics.common.exception.MissingTenantException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 租户解析唯一入口（C4 Step 3）。
 *
 * <p>把原先散落在 7 个模块 {@code MybatisPlusConfig} 里的私有 {@code resolveTenantId()}
 * 收敛成一处：优先级 <b>HTTP 请求头 tenantId（网关注入）→ TenantContextHolder → 拒绝</b>，
 * <b>不再回落 0</b>。</p>
 *
 * <p>为什么用静态门面而不是 Bean：租户表达式要喂给 MyBatis-Plus 的
 * {@code TenantLineHandler}，各模块配置类都是静态内部类写法；统一成一个静态入口后，
 * 各模块只需把方法体换成一行 {@code TenantResolver.getTenantId()}，口径不可能再分叉。</p>
 *
 * <p><b>严格开关</b>：{@code xinfei.tenant.strict=true} 时缺租户/租户非法直接抛
 * {@link MissingTenantException}（业务 code=403）；默认 false 保持既有回落 0 的行为，
 * 等 dev/test 灰度验证后再打开（与 C4 §8「开关默认 false」一致）。
 * 开关在启动时由 {@code TenantResolverAutoConfiguration} 从 Environment 读一次。</p>
 */
@Slf4j
public final class TenantResolver {

    /** 严格模式开关（启动时注入，默认 false） */
    private static volatile boolean strict = false;

    /** 无租户上下文时严格模式之前的历史兜底值 */
    public static final long FALLBACK_TENANT_ID = 0L;

    private TenantResolver() {
    }

    /**
     * 启动时初始化严格开关（由各服务 AutoConfiguration 调用一次）。
     */
    public static void init(boolean strictMode) {
        strict = strictMode;
        log.info("[租户解析] 严格模式 {}", strict ? "已开启（缺租户即 403）" : "关闭（缺租户仍回落 0，待灰度）");
    }

    public static boolean isStrict() {
        return strict;
    }

    /**
     * 解析当前租户ID。
     *
     * @return 租户ID；非严格模式下缺失时返回 0（历史行为）
     * @throws MissingTenantException 严格模式下头缺失、空白或非法（不是数字）
     */
    public static Long getTenantId() {
        String header = currentTenantHeader();
        if (StringUtils.hasText(header)) {
            try {
                long parsed = Long.parseLong(header.trim());
                if (parsed > 0) {
                    return parsed;
                }
                log.warn("[租户解析] tenantId 头非正数，按缺失处理: {}", header);
            } catch (NumberFormatException e) {
                if (strict) {
                    throw new MissingTenantException("tenantId 请求头非法: " + header);
                }
                log.warn("[租户解析] tenantId 头非法，按回落处理: {}", header);
                return FALLBACK_TENANT_ID;
            }
        }
        Long context = TenantContextHolder.getTenantId();
        if (context != null && context > 0) {
            return context;
        }
        if (strict) {
            throw new MissingTenantException();
        }
        return FALLBACK_TENANT_ID;
    }

    /**
     * 是否有可用的租户上下文（头或线程上下文），供排查/日志使用。
     */
    public static boolean hasTenantContext() {
        if (StringUtils.hasText(currentTenantHeader())) {
            return true;
        }
        Long context = TenantContextHolder.getTenantId();
        return context != null && context > 0;
    }

    private static String currentTenantHeader() {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            HttpServletRequest request = attributes.getRequest();
            String value = request.getHeader(AsyncRequestHeaders.TENANT_ID);
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        // 异步富化线程（AsyncRequestHeaders.supplyAsync）没有请求上下文，
        // 回退提交线程抓取的头快照；否则租户恒回落 0，造成跨租户可见风险。
        String snapshot = AsyncRequestHeaders.get(AsyncRequestHeaders.TENANT_ID);
        return StringUtils.hasText(snapshot) ? snapshot : null;
    }
}
