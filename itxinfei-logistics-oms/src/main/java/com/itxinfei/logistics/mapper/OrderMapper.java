package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 订单 Mapper 接口
 */
@Component
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /**
     * 按订单ID跨租户反查所属租户（系统态兜底）。
     *
     * <p>MQ 消费线程无 HTTP 上下文，事件体未携带 tenantId 时（历史消息/异常发布），
     * 监听器用本方法先拿到真实租户再建立 {@code TenantContextHolder}；
     * orderId 全局唯一且事件已经由订单状态变更触发，故显式忽略租户隔离。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT tenant_id FROM oms_order WHERE id = #{orderId} LIMIT 1")
    Long selectTenantIdById(@Param("orderId") Long orderId);

    /**
     * 自提点核销统计聚合（A-6 /《108》§3.4）。
     *
     * <p>周期按 {@code pickup_arrive_time} 归属 [start, end)；一行返回原始计数与平均取件分钟，
     * 比率由服务层计算，避免 SQL 端除零口径差异。多租户插件按当前线程租户自动隔离。</p>
     */
    @Select("""
            <script>
            SELECT COUNT(*) AS arrivedCount,
                   SUM(CASE WHEN pickup_verify_time IS NOT NULL THEN 1 ELSE 0 END) AS verifiedCount,
                   SUM(CASE WHEN pickup_verify_method = 'PROXY' THEN 1 ELSE 0 END) AS proxyVerifiedCount,
                   SUM(CASE WHEN pickup_verify_time IS NULL
                            AND pickup_arrive_time &lt;= NOW() - INTERVAL 7 DAY THEN 1 ELSE 0 END) AS overdue7dCount,
                   IFNULL(AVG(CASE WHEN pickup_verify_time IS NOT NULL
                                  THEN TIMESTAMPDIFF(MINUTE, pickup_arrive_time, pickup_verify_time)
                                  END), 0) AS avgPickupMinutes
            FROM oms_order
            WHERE delivery_mode = 2
              AND pickup_org_id = #{orgId}
              AND pickup_arrive_time IS NOT NULL
              AND pickup_arrive_time &gt;= #{start}
              AND pickup_arrive_time &lt; #{end}
            </script>
            """)
    Map<String, Object> selectOutletStats(@Param("orgId") Long orgId,
                                          @Param("start") LocalDateTime start,
                                          @Param("end") LocalDateTime end);
}
