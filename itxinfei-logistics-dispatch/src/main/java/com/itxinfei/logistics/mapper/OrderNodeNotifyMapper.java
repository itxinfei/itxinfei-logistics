package com.itxinfei.logistics.mapper;

import com.itxinfei.logistics.DTO.ordernode.OrderNodeNotifyRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单节点触达扫描只读 Mapper（MSG-02 扩面：《55》MSG-02）。
 *
 * <p>扫描「最近进入某个节点、且站内信尚未投递过」的订单，供 {@code OrderNodeNotifyTask}
 * 逐条投客户站内信与短信。选三个事件覆盖不到的节点：已取消(12) / 派送中(9) /
 * 到达终端网点(7，由 work 域运单 ARRIVED_END(4) 同步而来)。</p>
 *
 * <p><b>为什么不用事件</b>：单体形态下 RabbitMQ 关闭（{@code xinfei.gps.realtime.rabbit.enabled=false}），
 * oms/work 的领域事件到不了 dispatch；扫描式则微服务/单体跑同一份代码，双形态铁律自守。
 * 代价是时效＝Job 周期（秒级~分钟级），且「进入状态的时间」用 {@code update_time} 近似
 * （订单表没有各状态的独立时间戳列）。窗口取大一些（默认 60 分钟）降低漏扫概率，
 * 重复命中由站内信 uk_biz_node 幂等挡住。</p>
 *
 * <p><b>租户口径（沿用 MON-03 实测结论）</b>：dispatch 的 {@code MybatisPlusConfig} 注册了
 * {@code TenantLineInnerInterceptor}，会自动给 SQL 里的表追加 {@code AND tenant_id = 当前线程租户}。
 * 主表 {@code oms_order} 交给拦截器（Job 在扫描前已绑定租户）；子查询 {@code sys_notify_record}
 * 显式带 {@code #{tenantId}}——拦截器若也追加一次，两个条件同值不冲突；若不追加，
 * 也不至于把判重漏到别的租户。绝不写死常量 tenant_id（会变成恒空条件）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Component
@Mapper
public interface OrderNodeNotifyMapper {

    /**
     * 扫描待触达订单：指定状态 + 更新时间窗口 + 站内信未投递过。
     *
     * <p>幂等判据与 auth 侧 {@code NotifyService#push} 完全对齐：
     * {@code receiver_type=2 + user_id=member_id + business_type='ORDER' + business_id=订单id + node=节点码}
     * （tenant_id 见类注释）。因此「已投过」的判定与真实投递口径一致，不会各说各话。</p>
     *
     * @param status   订单状态码（见 OrderStatus：12 已取消 / 9 派送中 / 7 网点出库≈到达终端网点）
     * @param node     站内信节点码（CANCELLED / DISPATCHING / ARRIVED_END）
     * @param tenantId 当前租户（仅用于子查询的显式条件）
     * @param after    节点时间下限（update_time &gt;= after）
     * @param limit    单轮上限（防一轮捞全库打爆下游）
     * @return 待触达订单行
     */
    @Select("SELECT o.id AS order_id, o.member_id AS member_id, o.order_no AS order_no, "
            + "o.receiver_phone AS receiver_phone, o.sender_phone AS sender_phone "
            + "FROM oms_order o "
            + "WHERE o.status = #{status} AND o.deleted = 0 "
            + "AND o.update_time >= #{after} "
            // 只扫有下单会员的单：本任务的触达对象是下单会员（与《55》MSG-02「仅投下单会员」一致），
            // 无会员列会让 NOT EXISTS 恒真，同一散客单每轮被反复捞出、短信重复发。
            + "AND o.member_id IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM sys_notify_record n "
            + "  WHERE n.tenant_id = #{tenantId} AND n.receiver_type = 2 "
            + "    AND n.user_id = o.member_id AND n.business_type = 'ORDER' "
            + "    AND n.business_id = o.id AND n.node = #{node}) "
            + "ORDER BY o.update_time ASC "
            + "LIMIT #{limit}")
    List<OrderNodeNotifyRow> selectPendingOrders(@Param("status") int status,
                                                 @Param("node") String node,
                                                 @Param("tenantId") long tenantId,
                                                 @Param("after") LocalDateTime after,
                                                 @Param("limit") int limit);
}
