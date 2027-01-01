package com.itxinfei.logistics.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Component;

/**
 * 运维告警扫描只读 Mapper（MON-03 最小可观测，《135》§0.3 B 组）。
 *
 * <p>只做 COUNT 查询，不写任何数据。四张待发箱/补偿表分布在 oms 与 work 域，
 * 但它们与 dispatch 同库（xinfei_tms），且 dispatch 已有直查 oms_ 表的先例
 * （{@code BusinessOperationServiceImpl} / {@code RouteRecalculationServiceImpl}），
 * 故直接只读统计，不为「数几条失败」新增跨服务内部端点。</p>
 *
 * <p><b>租户口径（实测踩过坑）</b>：dispatch 的 {@code MybatisPlusConfig} 注册了
 * {@code TenantLineInnerInterceptor}，会给 SQL 自动追加 {@code AND tenant_id = 当前线程租户}，
 * 唯一被忽略的表是 {@code event_outbox}（见 {@code DispTenantLineHandler#ignoreTable}）。
 * 因此：</p>
 * <ul>
 *   <li>结算待发箱、网点库存待发箱、签收补偿三张表——<b>SQL 不写 tenant_id</b>，
 *       由拦截器按线程租户过滤（{@code OpsAlertScanService} 在扫描前已绑定租户）；</li>
 *   <li>{@code event_outbox}——拦截器不处理，<b>必须显式传 tenantId</b>。</li>
 * </ul>
 * <p>若给前三张表也写死 tenant_id，会变成 {@code tenant_id = 1 AND tenant_id = 0}
 * 恒空（2026-12-31 实测：临时测试未绑租户时四个计数全 0，而 JDBC 直查为 1）。</p>
 *
 * <p>状态口径（与各实体常量一致）：</p>
 * <ul>
 *   <li>{@code oms_settlement_outbox} / {@code oms_outlet_stock_outbox} / {@code event_outbox}：
 *       0 待发、1 已发、2 发送失败（重试超限）</li>
 *   <li>{@code work_sign_compensation}：0 待处理、1 成功、2 失败待人工</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Component
@Mapper
public interface OpsAlertScanMapper {

    /**
     * 结算待发箱发送失败条数（租户由拦截器过滤）。
     *
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM oms_settlement_outbox WHERE status = 2")
    long countSettlementOutboxFailed();

    /**
     * 网点库存待发箱发送失败条数（租户由拦截器过滤）。
     *
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM oms_outlet_stock_outbox WHERE status = 2")
    long countOutletStockOutboxFailed();

    /**
     * 领域事件待发箱发送失败条数（该表被拦截器忽略，必须显式传租户）。
     *
     * @param tenantId 租户
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM event_outbox WHERE tenant_id = #{tenantId} AND status = 2")
    long countEventOutboxFailed(@Param("tenantId") long tenantId);

    /**
     * 签收回调补偿失败待人工条数（租户由拦截器过滤）。
     *
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM work_sign_compensation WHERE status = 2")
    long countSignCompensationFailed();

    /**
     * 结算待发箱长时间未发出条数（租户由拦截器过滤）。
     *
     * @param hours 小时数（调用方保证为正整数常量，非用户输入）
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM oms_settlement_outbox WHERE status = 0 "
            + "AND create_time < DATE_SUB(NOW(), INTERVAL #{hours} HOUR)")
    long countSettlementOutboxStuck(@Param("hours") int hours);

    /**
     * 网点库存待发箱长时间未发出条数（租户由拦截器过滤）。
     *
     * @param hours 小时数
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM oms_outlet_stock_outbox WHERE status = 0 "
            + "AND create_time < DATE_SUB(NOW(), INTERVAL #{hours} HOUR)")
    long countOutletStockOutboxStuck(@Param("hours") int hours);

    /**
     * 领域事件待发箱长时间未发出条数（该表被拦截器忽略，必须显式传租户）。
     *
     * @param tenantId 租户
     * @param hours    小时数
     * @return 条数
     */
    @Select("SELECT COUNT(*) FROM event_outbox WHERE tenant_id = #{tenantId} AND status = 0 "
            + "AND create_time < DATE_SUB(NOW(), INTERVAL #{hours} HOUR)")
    long countEventOutboxStuck(@Param("tenantId") long tenantId, @Param("hours") int hours);
}
