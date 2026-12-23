package com.itxinfei.logistics.gateway.config;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.reactor.context.SaReactorSyncHolder;
import cn.dev33.satoken.reactor.filter.SaReactorFilter;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.util.SaResult;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;

/**
 * 网关统一鉴权：匿名白名单放行，其余路径必须持有有效登录 token。
 *
 * 说明（Sa-Token v1.46 Reactor 模型）：
 *   - setAuth 的入参为 null，当前 exchange 要从 SaReactorSyncHolder 取；
 *   - setError 的返回字符串会被 writeResult 以 text/plain 写回，
 *     故这里自行设置 JSON Content-Type 与 HTTP 状态码。
 */
@Configuration
public class SaTokenConfigure {

    @Bean
    public SaReactorFilter saReactorFilter() {
        return new SaReactorFilter()
                .addInclude("/**")
                // 排除：favicon + Actuator 健康探针。网关是 WebFlux，SaReactorFilter 作为全局 WebFilter
                // 对 /actuator/** 同样生效（区别于 MVC 业务拦截器默认不拦 Actuator 端点），若不显式排除，
                // 容器内 healthcheck 无 token 探活 /actuator/health 会被打成 401，导致网关恒为 unhealthy。
                // 仅放行 health（management 默认只暴露该端点，无库、仅进程级存活，不含敏感信息）。
                .addExclude("/favicon.ico", "/actuator/health", "/actuator/health/**",
                        // 动态表单匿名公开段（《113》）：addExclude 在 filter 层直接跳过 setAuth（favicon 同机制实测可靠；
                        // setAuth 内 SaRouter.stop() 对新增条目实测未拦截——SCG 5.0 Reactor 模型 stop 语义差异，勿回改）。
                        // isPublic 总开关 + 已发布校验 + IP 限流仍在 auth 侧兜底；/api/v1/forms 其余端点仍要登录。
                        "/api/v1/forms/public/**")
                .setAuth(obj -> {
                    ServerWebExchange exchange = SaReactorSyncHolder.getExchange();
                    // CORS 预检请求放行（正常情况下已由 CorsWebFilter 处理，双保险）
                    if (exchange.getRequest().getMethod() != null
                            && "OPTIONS".equalsIgnoreCase(exchange.getRequest().getMethod().name())) {
                        return;
                    }
                    // 白名单：认证服务匿名接口（验证码 / 登录）
                    SaRouter.match("/api/auth/anno/**").stop();
                    // 白名单：附件图片查看（<img src> 无法携带 token；URL 末段为随机 uuid，不可枚举）
                    SaRouter.match("/api/file/view/**").stop();
                    // 白名单：运单分享页只读视图（《79》卡 H-5，收件人不登录也能看；凭 32 位随机 token 鉴权，
                    // 且只暴露脱敏字段）。只放行 public 段，/api/share/link/** 生成/撤销仍要登录。
                    SaRouter.match("/api/share/public/**").stop();
                    // 白名单：动态表单匿名公开段（《113》，isPublic 总开关 + is_public 表单 + IP 限流在 auth 侧兜底；
                    // 仅放行 public 段，/api/v1/forms 其余端点仍要登录）。
                    SaRouter.match("/api/v1/forms/public/**").stop();
                    // 白名单：SSE 建流端点（《100》§SPEC-4.2）。EventSource 无法携带 token 头，
                    // 故放行后由 itxinfei-logistics-web-manager StreamController 校验 query 短 token + Redis。
                    // 只放行建流本身；/api/manager/stream-manager/gps/token（签发）仍要正常登录态。
                    SaRouter.match("/api/manager/stream-manager/gps").stop();
                    // 白名单：支付渠道服务器回调（微信/支付宝）。渠道服务器发起，天然无登录态，
                    // 安全由渠道验签兜底（WxJava 平台证书验签 / AlipaySignature.rsaCheckV1），
                    // 验签失败一律拒绝；prod 下 MockPayChannel 不注册，不存在伪造入口。
                    // 2026-12-23 补：此前缺此条，真实回调全部被 checkLogin 拦成 401。
                    SaRouter.match("/api/oms/pay/callback/**").stop();
                    // 其余路径一律要求登录
                    SaRouter.match("/**", r -> StpUtil.checkLogin());
                    // 网关只做登录态校验（认证 Authentication），不在此做角色鉴权（Authorization）：
                    // itxinfei-logistics-gateway 不依赖 itxinfei-logistics-common，classpath 没有 SharedSessionStpInterface，此处若调
                    // StpUtil.checkRole(...) 会落到 Sa-Token 默认空实现（角色恒为空），把所有用户
                    // （含 ADMIN）一律打成 403、后台全锁。X-01 各端角色绑定必须下沉到有角色数据的下游：
                    // itxinfei-logistics-auth 的 StpInterfaceImpl（查库）与各 itxinfei-logistics-web-* BFF（SharedSessionStpInterface 读会话）。
                })
                .setError(e -> {
                    ServerWebExchange exchange = SaReactorSyncHolder.getExchange();
                    ServerHttpResponse response = exchange.getResponse();
                    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

                    SaResult body = new SaResult();
                    if (e instanceof NotLoginException) {
                        response.setStatusCode(HttpStatus.UNAUTHORIZED);
                        body.setCode(401);
                        body.setMsg("GWV3_未登录或登录已过期，请重新登录");
                    } else {
                        response.setStatusCode(HttpStatus.INTERNAL_SERVER_ERROR);
                        body.setCode(500);
                        body.setMsg(e.getMessage());
                    }
                    return SaManager.getSaJsonTemplate().objectToJson(body);
                });
    }
}
