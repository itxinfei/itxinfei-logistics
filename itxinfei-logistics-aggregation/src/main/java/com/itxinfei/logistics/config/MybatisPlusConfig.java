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

import java.util.Set;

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
     * 聚合域租户处理器：只对本模块 SQL 实际涉及、且确实带 tenant_id 列的表注入租户条件。
     *
     * <p>R-agg-005：原实现 {@code ignoreTable} 恒返回 false，等于「所有表都注入 tenant_id」——
     * 它能跑通纯靠 DDL 巧合（恰好每条 SQL 的表都有该列）。一旦后续新增不含 tenant_id 的
     * 表（如全局字典、系统表）或引入带别名/自连接的写法，轻则 SQL 报未知列，重则条件歧义。
     * 现改为显式表白式白名单：名单内注入，名单外一律忽略。</p>
     */
    private static class AggregationTenantLineHandler implements TenantLineHandler {

        /**
         * 允许注入租户条件的表（口径＝本模块 mapper SQL 实际读过的表，均含 tenant_id 列）：
         * work 作业链四表 + oms_order + sys_user + 热力图底座四表（iot 定位/告警 + sys_org +
         * 寄件地址簿；见 DensityMapper.xml）。
         */
        private static final Set<String> TENANT_TABLES = Set.of(
                "work_transport_order",
                "work_task_transport",
                "work_driver_job",
                "work_pickup_dispatch_task",
                "oms_order",
                "sys_user",
                "iot_truck_location",
                "iot_alarm_record",
                "sys_org",
                "member_address_book");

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
            return !TENANT_TABLES.contains(tableName);
        }
    }

    private static long resolveTenantId() {
        // C4 Step 3：租户解析唯一入口在 common（严格模式下缺租户/非法租户直接抛 MissingTenantException）
        return TenantResolver.getTenantId();
    }
}
