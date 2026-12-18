package com.itxinfei.logistics.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.itxinfei.logistics.common.context.TenantResolver;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Mybatis-Plus 配置：多租户 + 分页（口径对齐 itxinfei-logistics-work）。
 *
 * <p>本模块查询涉及 work_pickup_dispatch_task / oms_order / work_transport_order，均带 tenant_id 列，
 * 全部纳入租户隔离；租户值解析顺序：HTTP tenantId 头 → TenantContextHolder → 0。</p>
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 多租户插件必须排在分页插件之前
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(new AggregationTenantLineHandler()));
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * 聚合域租户处理器：涉及的 3 张表全部带 tenant_id，不排除任何表。
     */
    private static class AggregationTenantLineHandler implements TenantLineHandler {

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
            return false;
        }
    }

    private static long resolveTenantId() {
        // C4 Step 3：租户解析唯一入口在 common（严格模式下缺租户/非法租户直接抛 MissingTenantException）
        return TenantResolver.getTenantId();
    }
}
