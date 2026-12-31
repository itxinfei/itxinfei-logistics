package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@Mapper
public interface RoutePlanMapper extends BaseMapper<RoutePlanEntity> {

    /**
     * M3 自动生效任务专用：列出「待确认且已过确认窗口」的租户 ID。
     *
     * <p>必须忽略多租户过滤：调度线程没有 HTTP 头也没有 {@code TenantContextHolder} 上下文，
     * 走默认拦截器会拼出 {@code tenant_id = 0}（{@code TenantResolver} 非严格模式回落值），
     * 永远扫不到任何行——与 {@code event_outbox} 补偿任务同款缺陷（见 MybatisPlusConfig#ignoreTable 注释）。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT DISTINCT tenant_id FROM disp_route_plan "
            + "WHERE recalc_status = 1 AND pending_time < #{deadline} AND deleted = 0 LIMIT 500")
    List<Long> selectPendingTenantIds(@Param("deadline") LocalDateTime deadline);
}
