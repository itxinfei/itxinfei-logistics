package com.itxinfei.logistics.common.feign;

import cn.dev33.satoken.same.SaSameUtil;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 服务间 Feign 出站拦截器（原 itxinfei-logistics-service-auth-api 的 InternalAuthRequestInterceptor，
 * 2026-10-16 随 T-SEC-04 七服务入站鉴权全量收口移入 itxinfei-logistics-common，使全部服务出站统一携带凭证）：
 * <ol>
 *   <li>注入 Same-Token：itxinfei-logistics-auth 与全部业务服务（itxinfei-logistics-base/oms/work/user/dispatch/aggregation/
 *       file-server）已启用 Same-Token 入站校验，不带凭证的内部调用将被 401 拒绝；</li>
 *   <li>透传 tenantId 头，供下游 /internal 免登录端点在免登录场景下解析租户。</li>
 * </ol>
 *
 * <p>仅依赖 sa-token-core；Same-Token 的 Redis 共享由调用方引入 sa-token starter +
 * redis-jackson 并配置同一 Redis（token-name 统一为 token）来保证。</p>
 *
 * <p><b>装配方式</b>：由 {@code CommonFeignAutoConfiguration} 经
 * {@code META-INF/spring/...AutoConfiguration.imports} 注册为 Bean。此类不再标 {@code @Component}
 * ——各服务启动类扫描根不一（auth/gateway/optimizer 位于 {@code com.itxinfei.logistics.*} 子包，
 * 扫不到 common），单靠组件扫描会静默漏装配；自动配置对全部服务一致生效。</p>
 */
@Slf4j
public class SameTokenRequestInterceptor implements RequestInterceptor {

    public static final String TENANT_HEADER = "tenantId";

    /**
     * 登录 token 请求头（与网关注入的 JWT 头字段一致），服务间透传后下游可复用共享 token-session
     */
    public static final String TOKEN_HEADER = "token";

    /** 网关注入的操作人 ID 头（ForwardSameTokenFilter#USER_ID_HEADER），下游据此记录 uploadBy / 做归属校验 */
    public static final String USER_ID_HEADER = "userid";

    @Override
    public void apply(RequestTemplate template) {
        // 1. 注入 Same-Token
        try {
            template.header(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());
        } catch (Exception e) {
            // Redis 暂不可用不阻断请求构造；下游强校验失败会以 401 触发 fallback，可被感知
            log.debug("注入 Same-Token 失败: {}", e.getMessage());
        }
        // 2. 透传原始登录 token：网关只注入 userid/tenantId，不注入 name/stationid，
        // 下游（work/oms 等）审计字段依赖共享 token-session 的操作人姓名/岗位，
        // 没有 token 头则 StpUtil.getTokenSession() 无上下文可读（实测 operator_name 落库为 system）
        try {
            String token = null;
            ServletRequestAttributes tokenAttrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (tokenAttrs != null) {
                token = tokenAttrs.getRequest().getHeader(TOKEN_HEADER);
            }
            if (!StringUtils.hasText(token)) {
                try {
                    token = StpUtil.getTokenValue();
                } catch (Throwable ignored) {
                    // 系统态无登录上下文，跳过
                }
            }
            if (StringUtils.hasText(token)) {
                template.header(TOKEN_HEADER, token);
            }
        } catch (Exception e) {
            log.debug("透传 token 失败: {}", e.getMessage());
        }
        // 3. 透传租户ID
        // 用户态（HTTP 链路）：优先读网关注入的 tenantId 请求头；
        // 系统态（XXL-Job 等无线程请求的场景）：请求头缺失时回退读 TenantContextHolder。
        try {
            String tenantId = null;
            ServletRequestAttributes attributes =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attributes != null) {
                tenantId = attributes.getRequest().getHeader(TENANT_HEADER);
            }
            if (!StringUtils.hasText(tenantId)) {
                Long contextTenantId = TenantContextHolder.getTenantId();
                if (contextTenantId != null) {
                    tenantId = String.valueOf(contextTenantId);
                }
            }
            if (StringUtils.hasText(tenantId)) {
                template.header(TENANT_HEADER, tenantId);
            }
        } catch (Exception e) {
            log.debug("透传 tenantId 失败: {}", e.getMessage());
        }
        // 4. 透传操作人 ID：文件服务 uploadBy 落库与删除归属校验依赖该头；
        //    网关已先剥离客户端伪造的同名头再按 token-session 重新注入，这里只做原样转发。
        try {
            ServletRequestAttributes userAttrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            String userId = userAttrs == null ? null : userAttrs.getRequest().getHeader(USER_ID_HEADER);
            if (StringUtils.hasText(userId)) {
                template.header(USER_ID_HEADER, userId.trim());
            }
        } catch (Exception e) {
            log.debug("透传 userid 失败: {}", e.getMessage());
        }
    }
}
