package com.itxinfei.logistics.gateway.filter;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.same.SaSameUtil;
import cn.dev33.satoken.stp.StpUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 转发鉴权：请求转发到下游前注入：
 * 1) Same-Token：子服务据此确认请求来自网关，堵住绕过网关直连子服务；
 * 2) tenantId：已登录请求按 token 查 token-session 取出租户ID透传，供下游 /internal 免登录端点解析租户；
 * 3) orgid：同一 token-session 里的操作人主机构，供 FEAT-022 组织行级隔离判定数据归属。
 */
@Slf4j
@Component
public class ForwardSameTokenFilter implements GlobalFilter, Ordered {

    public static final String TOKEN_HEADER = "token";
    public static final String TENANT_HEADER = "tenantId";
    public static final String USER_ID_HEADER = "userid";
    /** FEAT-022：操作人主机构（sys_org.id）头，下游据此做组织行级隔离 */
    public static final String ORG_ID_HEADER = "orgid";
    public static final String SESSION_TENANT_ID = "tenantId";
    /** token-session 中主机构的键（与 auth 登录写入口径一致） */
    public static final String SESSION_ORG_ID = "orgId";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // 先剥离客户端可能伪造的租户/用户/机构头，再由服务端按 token 重新注入：
        // 不剥离时攻击者自带 tenantId:1 会覆盖 token-session 的真实租户，
        // 配合后端「无 header回落 tenant 0」的口径形成越权读取（真实漏洞，非理论）。
        ServerHttpRequest.Builder builder = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(TENANT_HEADER);
                    headers.remove(USER_ID_HEADER);
                    headers.remove(ORG_ID_HEADER);
                })
                .header(SaSameUtil.SAME_TOKEN, SaSameUtil.getToken());

        // 已登录请求：按 token 查会话信息，透传租户/机构/用户ID（不依赖 Reactor 上下文持有者）
        String tokenValue = exchange.getRequest().getHeaders().getFirst(TOKEN_HEADER);
        if (tokenValue != null && !tokenValue.isEmpty()) {
            try {
                // token-session：承载本次登录写入的 tenantId/orgId（详见 auth 登录入口）
                SaSession tokenSession = StpUtil.getTokenSessionByToken(tokenValue);
                Object tenantId = tokenSession.get(SESSION_TENANT_ID);
                if (tenantId != null) {
                    builder.header(TENANT_HEADER, String.valueOf(tenantId));
                }
                // FEAT-022：主机构可空（auth 侧判空后才写），缺失时不注入，下游按「不限制」处理
                Object orgId = tokenSession.get(SESSION_ORG_ID);
                if (orgId != null) {
                    builder.header(ORG_ID_HEADER, String.valueOf(orgId));
                }

                // 登录用户ID走独立的 token→loginId 映射，供下游 TokenAuthInterceptor 兜底校验。
                // 说明：Sa-Token 的 SaSession#getLoginId() 仅对 Account-Session 有效，
                // Token-Session 上不携带 loginId，公开 API 无法从同一次 token-session 读取中派生，
                // 故此处保留第二次读取；不在本次改造范围内臆造内部键拼接方式。
                Object loginId = StpUtil.getLoginIdByToken(tokenValue);
                if (loginId != null) {
                    builder.header(USER_ID_HEADER, String.valueOf(loginId));
                }
            } catch (Exception e) {
                // token 失效/Redis 抖动等不阻断转发：缺头时下游按未登录鉴权自行拒绝
                log.debug("[网关转发] token 会话解析失败，跳过租户/用户头注入: token={}", tokenValue, e);
            }
        }

        return chain.filter(exchange.mutate().request(builder.build()).build());
    }

    @Override
    public int getOrder() {
        // 在 NettyRoutingFilter 真正转发之前执行
        return -100;
    }
}
