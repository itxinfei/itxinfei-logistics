package com.itxinfei.logistics.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.same.SaSameUtil;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sa-Token 拦截配置（2026-10-11 防绕网关直连加固）：
 * <ol>
 *   <li>Same-Token：所有 HTTP 请求必须来自网关——网关转发时统一注入该凭证，
 *       堵住绕过网关直连 8192 端口访问轨迹/告警接口；</li>
 *   <li>登录校验：itxinfei-logistics-netty 的 HTTP 端点（轨迹查询/回放、告警查询处理、HTTP 上报）均为登录后前端调用，全部要求登录。</li>
 * </ol>
 * 注意：TCP 设备上报（NettyServer 8194 长连接）与 RabbitMQ 消费不经过 Spring MVC，不受本拦截器影响。
 *
 * <p>服务间例外（2026-10-18）：BFF 经 Feign 调用 itxinfei-logistics-netty 时只携带 Same-Token（无登录 token），
 * 需将对应端点排除登录校验，否则第二道拦截器必 401：
 * <ul>
 *   <li>{@code /alarm/report}：itxinfei-logistics-web-courier（D-41）/ itxinfei-logistics-web-driver（D-57）异常上报转发；</li>
 *   <li>{@code /alarm/internal/**}（2026-12-15，《79》卡 H-2）：itxinfei-logistics-dispatch 的
 *       etaDeviationScanTask 落 ETA 偏离告警，属纯系统定时任务，无登录态。</li>
 * </ul>
 * 安全性不变：外部流量仍受网关登录闸门约束，且第一道 Same-Token 校验对上述路径照常生效（防绕网关直连）。</p>
 *
 * <p>C4 Step 1（2026-12-17）：{@code /trace/byTasks} 已从登录豁免中移除。此前它被豁免后，
 * 任何持有效登录 token 的外部请求都能直查任意运输任务的轨迹（水平越权面）；现要求先过登录校验，
 * 跨用户归属由 {@code GpsTraceController} 按角色与 owner 判定（Step 2.1）。
 * 唯一的内部调用方是 itxinfei-logistics-web-customer 的 OrderTraceController，
 * 该链路经 {@code SameTokenRequestInterceptor} 透传用户 token（有请求上下文时取请求头 token），
 * 因此不受影响。</p>
 *
 * <p>dev 例外（2026-10-19）：{@code /mock/**} 测试数据生成器手动直调入口（docker exec 容器内
 * curl，无网关凭证亦无登录 token），两道拦截均放行；生产侧由 MockGuardCondition 三把锁
 * 拦住——Bean 不装配即 404，放行清单不构成攻击面（见 com.itxinfei.logistics.mock 包）。</p>
 */
@Configuration
public class SaTokenConfigure implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 网关身份凭证校验：不经业务排除（与 itxinfei-logistics-auth 同一姿势）
        // /actuator/** 放行：compose HTTP 探针不带 Same-Token，纳入校验必 401
        // （run#297 auto-deploy 网关修后轮到 netty 探活失败全量回滚的根因，2026-10-14）
        registry.addInterceptor(new SaInterceptor(handle -> SaSameUtil.checkCurrentRequestToken()))
                .addPathPatterns("/**")
                .excludePathPatterns("/favicon.ico", "/actuator/**", "/mock/**");

        // 登录校验：itxinfei-logistics-netty 无匿名 HTTP 端点，默认全部要求登录；
        // 例外仅剩纯系统任务端点（见类注释）。/trace/byTasks 已收口，跨用户归属交给 Step 2.1。
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/**")
                .excludePathPatterns("/actuator/**", "/alarm/report", "/alarm/internal/**", "/mock/**");
    }
}
