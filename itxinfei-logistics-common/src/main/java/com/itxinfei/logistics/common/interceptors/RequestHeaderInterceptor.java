package com.itxinfei.logistics.common.interceptors;

import com.itxinfei.logistics.common.context.AsyncRequestHeaders;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Feign 请求拦截器
 *
 * <p>透传网关注入的用户身份头（userid）与租户头（tenantId），保证 Feign 跨服务调用时
 * 下游可识别当前用户与租户（如 itxinfei-logistics-oms PayController 的身份校验依赖 userid 头；
 * itxinfei-logistics-oms/itxinfei-logistics-user 等多租户插件的 tenant_id 过滤依赖 tenantId 头，缺失时下游回落租户 0
 * 导致查询恒空）。
 *
 * <p>取值顺序：① 当前 HTTP 请求头（请求线程内的 Feign 调用）；② {@link AsyncRequestHeaders}
 * 抓取的快照（{@code CompletableFuture} 等异步线程内的 Feign 富化调用，该线程没有请求上下文）；
 * ③ {@link TenantContextHolder} 系统态上下文（MQ 消费/定时任务线程，监听器入口已 setTenantId）。
 * 三处都缺失时不写头，下游按系统态/租户 0 处理。
 *
 * <p><b>装配方式</b>：由 {@code CommonFeignAutoConfiguration} 经
 * {@code META-INF/spring/...AutoConfiguration.imports} 注册为 Bean（各服务启动类扫描根不一，
 * 单靠组件扫描会静默漏装配）。</p>
 */
@Slf4j
public class RequestHeaderInterceptor implements RequestInterceptor {
    @Override
    public void apply(RequestTemplate template) {
        try {
            String userId = resolveHeader(AsyncRequestHeaders.USER_ID);
            if (StringUtils.isNotBlank(userId)) {
                template.header(AsyncRequestHeaders.USER_ID, userId);
            }
            String tenantId = resolveHeader(AsyncRequestHeaders.TENANT_ID);
            if (StringUtils.isNotBlank(tenantId)) {
                template.header(AsyncRequestHeaders.TENANT_ID, tenantId);
            }
            // FEAT-022：透传操作人主机构，供下游服务做组织行级隔离
            String orgId = resolveHeader(AsyncRequestHeaders.ORG_ID);
            if (StringUtils.isNotBlank(orgId)) {
                template.header(AsyncRequestHeaders.ORG_ID, orgId);
            }
            // 透传 token：monolith GatewayRoutingFilter 需从 token 解析 tenantId/userId 注入内部路径
            String token = resolveHeader("token");
            if (StringUtils.isNotBlank(token)) {
                template.header("token", token);
            }
        } catch (Exception e) {
            // 非 Web 上下文且无异步快照（如纯定时任务）时忽略，不影响调用；
            // 保留 debug 日志，便于排查「明明有请求头却没透传」的疑难场景（R-common-014）
            log.debug("[Feign头透传] 上下文不可用，跳过身份头注入: {}", e.getMessage());
        }
    }

    /**
     * 解析要透传的头：请求线程优先取当前请求；异步线程回退取 AsyncRequestHeaders 快照；
     * MQ/定时任务线程再回退取 TenantContextHolder（仅租户头有意义，用户头无系统态来源）。
     */
    private String resolveHeader(String name) {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            HttpServletRequest request = attributes.getRequest();
            String value = request.getHeader(name);
            if (StringUtils.isNotBlank(value)) {
                return value;
            }
        }
        // 异步富化线程：RequestContextHolder 为空，回退到提交线程抓的头快照
        String snapshotValue = AsyncRequestHeaders.get(name);
        if (StringUtils.isNotBlank(snapshotValue)) {
            return snapshotValue;
        }
        // MQ 消费/定时任务线程：租户头可取系统态上下文（监听器入口 setTenantId）
        if (AsyncRequestHeaders.TENANT_ID.equals(name)) {
            Long tenantId = TenantContextHolder.getTenantId();
            if (tenantId != null) {
                return String.valueOf(tenantId);
            }
        }
        return null;
    }
}
