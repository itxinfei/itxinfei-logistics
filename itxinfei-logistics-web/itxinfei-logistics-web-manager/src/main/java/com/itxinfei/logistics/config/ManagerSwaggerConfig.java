package com.itxinfei.logistics.config;

import com.itxinfei.logistics.common.interceptor.TokenAuthInterceptor;
import com.itxinfei.logistics.interceptor.ManagerOperLogInterceptor;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * springdoc-openapi 接口文档配置。
 * 文档地址：http://localhost:8186/swagger-ui/index.html
 */
@Configuration
public class ManagerSwaggerConfig implements WebMvcConfigurer {

    private final ManagerOperLogInterceptor operLogInterceptor;

    // 修改点：构造器参数加 @Lazy 破启动期 Bean 循环依赖（swaggerConfig→operLogInterceptor→LogFeign→环，
    // P0-9 部署联调暴露的启动失败；@Lazy 生成代理延迟到首次使用时解析 LogFeign，拦截器注册行为不变）
    public ManagerSwaggerConfig(@Lazy ManagerOperLogInterceptor operLogInterceptor) {
        this.operLogInterceptor = operLogInterceptor;
    }

    @Bean
    public OpenAPI customOpenApi() {
        return new OpenAPI().info(new Info()
                .title("心飞物流管理后台--接口文档")
                .version("1.0"));
    }

    /**
     * 注册 Token 鉴权拦截器（依赖网关透传 userid 头，直连端口时兜底拒绝）
     *
     * @param registry 拦截器注册器
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 排除匿名认证入口：standalone 双进程模式下 BffGatewayEmulatorFilter 剥掉 /api/manager 后
        // 请求 URI 为 /auth/anno/**（不是 /api/auth/anno/**），此时还没有登录 token，拦截器会因缺
        // userid 头直接 401，导致管理端登录页拿验证码/提交登录都被自己拦死（实测 captcha 401）。
        // 生产环境该路径由网关直达 auth 服务，不会进入本 BFF；放行不影响线上鉴权口径。
        // 另注：匿名入口在本地无对应控制器（handler 非 HandlerMethod），TokenAuthInterceptor 本就会放行，
        // 真正拦死它的是 common 的 RequiredRoleInterceptor（已由 xinfei.auth.anonymous-paths 默认放行）。
        registry.addInterceptor(new TokenAuthInterceptor())
                .addPathPatterns("/**")
                .excludePathPatterns("/auth/anno/**", "/api/auth/anno/**", "/actuator/**", "/internal/**", "/error");
        // T-SEC-04：/internal/** 不挂用户态权限码（系统态服务间调用无登录会话），但必须校验 Same-Token，
        // 否则直连 8161 端口即可绕过网关调用内部端点。与 work/base/dispatch 的 SameTokenConfigure 同口径，
        // 差别只在「只拦 /internal/**」——本 BFF 其余端点由网关注入登录态，全量拦会把正常请求打成 401。
        registry.addInterceptor(new com.itxinfei.logistics.common.interceptor.SameTokenAuthInterceptor())
                .addPathPatterns("/internal/**");
        // 操作审计（SYS-06 跨服务埋点）：写请求与「查看明文」…/plaintext 经 Feign 上报 itxinfei-logistics-auth，失败不影响业务
        registry.addInterceptor(operLogInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/actuator/**", "/internal/**", "/error");
    }
}
