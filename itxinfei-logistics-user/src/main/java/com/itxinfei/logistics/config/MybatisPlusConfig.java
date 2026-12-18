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
 * MyBatis-Plus 配置：多租户插件（必须排在分页插件之前）+ 分页插件
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 多租户插件必须排在分页插件之前；member_info / member_address_book 均带 tenant_id
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(new MemberTenantLineHandler()));
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * member 域租户处理器：两张 member_ 表全部带 tenant_id，不排除任何表。
     */
    private static class MemberTenantLineHandler implements TenantLineHandler {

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

    /**
     * 解析当前租户ID：
     * <ol>
     *   <li>HTTP 请求头 tenantId（itxinfei-logistics-gateway 登录后注入）；</li>
     *   <li>系统态线程上下文 {@link TenantContextHolder}（MQ 等无线程上下文场景）；</li>
     *   <li>回落 0。</li>
     * </ol>
     */
    private static long resolveTenantId() {
        // C4 Step 3：租户解析唯一入口在 common（严格模式下缺租户/非法租户直接抛 MissingTenantException）
        return TenantResolver.getTenantId();
    }
}
