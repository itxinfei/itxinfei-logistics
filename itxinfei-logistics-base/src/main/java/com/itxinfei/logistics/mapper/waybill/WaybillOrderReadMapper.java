package com.itxinfei.logistics.mapper.waybill;

import com.itxinfei.logistics.entity.waybill.WaybillCargoView;
import com.itxinfei.logistics.entity.waybill.WaybillOrderView;
import com.itxinfei.logistics.entity.waybill.WaybillSignView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 面单渲染用跨域只读查询（A-5）。
 *
 * <p>只读投影，不做任何写操作。查询会经 {@code TenantLineInnerInterceptor} 自动补 tenant_id 条件
 * （base 的 BaseTenantLineHandler 不排除任何表），因此调用前必须已建立租户上下文：
 * HTTP 链路来自请求头 tenantId；MQ 链路由监听器从事件体写入 {@code TenantContextHolder}。</p>
 *
 * <p>明文姓名/电话/地址只在本查询结果中存在，交给渲染层后立即脱敏（PI-01）。</p>
 */
@Mapper
public interface WaybillOrderReadMapper {

    /**
     * 订单展示字段（含 tenant_id，作为落库与越权基准）
     */
    @Select("""
            SELECT id AS orderId, tenant_id AS tenantId, order_no AS orderNo, carrier_code AS carrierCode,
                   sender_name AS senderName, sender_phone AS senderPhone, sender_address AS senderAddress,
                   receiver_name AS receiverName, receiver_phone AS receiverPhone, receiver_address AS receiverAddress,
                   amount AS freight, remark
            FROM oms_order
            WHERE id = #{orderId} AND deleted = 0
            """)
    WaybillOrderView selectOrder(@Param("orderId") Long orderId);

    /**
     * 货物明细（按 id 升序，保证同单多次渲染顺序一致）
     */
    @Select("""
            SELECT name, unit, quantity, weight, total_volume AS totalVolume
            FROM oms_order_cargo
            WHERE order_id = #{orderId} AND deleted = 0
            ORDER BY id
            """)
    List<WaybillCargoView> selectCargos(@Param("orderId") Long orderId);

    /**
     * 指定派件任务的签收信息（事件里带 dispatchTaskId 时优先用，避免同单多任务取错）
     */
    @Select("""
            SELECT t.courier_id AS courierId, u.name AS courierName,
                   t.sign_signature AS signSignature, t.sign_time AS signTime, t.confirm_time AS confirmTime
            FROM work_pickup_dispatch_task t
            LEFT JOIN sys_user u ON u.id = t.courier_id
            WHERE t.id = #{taskId} AND t.task_type = 2 AND t.deleted = 0
            LIMIT 1
            """)
    WaybillSignView selectSignByTask(@Param("taskId") Long taskId);

    /**
     * 派件任务签收信息（task_type=2 派件）；顺带 join sys_user 取快递员姓名。
     * 事件未带任务ID时按订单兜底：同一订单理论上只有一条派件任务，仍按 id 倒序取一条防历史脏数据。
     */
    @Select("""
            SELECT t.courier_id AS courierId, u.name AS courierName,
                   t.sign_signature AS signSignature, t.sign_time AS signTime, t.confirm_time AS confirmTime
            FROM work_pickup_dispatch_task t
            LEFT JOIN sys_user u ON u.id = t.courier_id
            WHERE t.order_id = #{orderId} AND t.task_type = 2 AND t.deleted = 0
            ORDER BY t.id DESC
            LIMIT 1
            """)
    WaybillSignView selectSign(@Param("orderId") Long orderId);
}
