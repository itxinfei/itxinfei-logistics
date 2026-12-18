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
 * MyBatis-Plus 配置类
 *
 * <p>disp_ 表全部带 tenant_id，注册「多租户 + 分页」，且多租户插件必须排在分页之前。</p>
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(new DispTenantLineHandler()));
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * disp 域租户处理器：disp_ 表全部带 tenant_id，按线程租户过滤；
     * 唯一例外 {@code event_outbox}（见 {@link #ignoreTable}）。
     */
    private static class DispTenantLineHandler implements TenantLineHandler {

        /**
         * 全局事件待发箱表名（D13）：不按线程租户过滤。
         */
        private static final String TABLE_EVENT_OUTBOX = "event_outbox";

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
            // 待发箱按 eventId 幂等、租户由代码显式落库（事件自带），补发走 xxl-job
            // 线程没有租户上下文；若按线程租户过滤，补偿任务将永远扫不到待发行（实测缺陷）
            return TABLE_EVENT_OUTBOX.equals(tableName);
        }
    }

    /**
     * 解析当前租户ID：
     * <ol>
     *   <li>HTTP 请求头 tenantId（itxinfei-logistics-gateway 登录后注入）；</li>
     *   <li>系统态线程上下文 {@link TenantContextHolder}（调度线程在落库前 set）；</li>
     *   <li>回落 0。</li>
     * </ol>
     */
    private static long resolveTenantId() {
        // C4 Step 3：租户解析唯一入口在 common（严格模式下缺租户/非法租户直接抛 MissingTenantException）
        return TenantResolver.getTenantId();
    }
}
