package com.itxinfei.logistics.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.itxinfei.logistics.common.context.OrgScopeResolver;
import com.itxinfei.logistics.common.context.TenantResolver;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.config.dynamic.PrivacyConfigKeys;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.mybatisplus.OrgScopeInnerInterceptor;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Mybatis Plus 相关配置类
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor(
            OrgScopeResolver orgScopeResolver,
            ObjectProvider<DynamicConfigService> dynamicConfigProvider) {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 多租户插件必须排在分页插件之前
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(new WorkTenantLineHandler()));
        // FEAT-022 组织行级隔离：只覆盖核心业务列表相关表，见 OrgScopeInnerInterceptor.DEFAULT_TABLE_COLUMNS
        // fail-policy 读 sys_config（open/strict），后台可改、约 30 秒生效，缺省 open 保持可用性优先
        interceptor.addInnerInterceptor(new OrgScopeInnerInterceptor(
                orgScopeResolver,
                OrgScopeInnerInterceptor.DEFAULT_TABLE_COLUMNS,
                () -> dynamicConfigProvider.getIfAvailable() != null
                        && "strict".equalsIgnoreCase(dynamicConfigProvider.getIfAvailable()
                        .get(PrivacyConfigKeys.ORGSCOPE_FAIL_POLICY, "open"))));
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * work 域租户处理器：work_ 表全部带 tenant_id。
     *
     * <p>唯一例外 {@code work_sign_compensation}（C2/SIG-006）：本地消息表自带 tenant_id 且由代码
     * 显式落库，补偿任务在 Job 线程执行、没有请求头也没有线程租户，若按线程租户过滤将永远
     * 扫不到待处理行（与 itxinfei-logistics-dispatch 的 event_outbox 同一口径）。</p>
     */
    private static class WorkTenantLineHandler implements TenantLineHandler {

        /**
         * 妥投本地消息补偿表名（C2/SIG-006）：不按线程租户过滤。
         */
        private static final String TABLE_SIGN_COMPENSATION = "work_sign_compensation";

        @Override
        public Expression getTenantId() {
            return new LongValue(resolveTenantId());
        }

        @Override
        public String getTenantIdColumn() {
            return "tenant_id";
        }

        @Override
        public boolean ignoreTable(String tableName) {
            // 补偿表按 requestNo 幂等、租户由代码显式落库（见 WorkSignCompensation 注释）
            return TABLE_SIGN_COMPENSATION.equals(tableName);
        }
    }

    /**
     * 解析当前租户ID：
     * <ol>
     *   <li>HTTP 请求头 tenantId（itxinfei-logistics-gateway 登录后注入）；</li>
     *   <li>系统态线程上下文 {@link TenantContextHolder}（定时任务/MQ 线程）；</li>
     *   <li>回落 0。</li>
     * </ol>
     */
    private static long resolveTenantId() {
        // C4 Step 3：租户解析唯一入口在 common（严格模式下缺租户/非法租户直接抛 MissingTenantException）
        return TenantResolver.getTenantId();
    }
}
