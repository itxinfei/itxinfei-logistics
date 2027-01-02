package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.entity.TaskTransport;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * <p>
 * 运输任务表 Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-01-08
 */
@Mapper
public interface TaskTransportMapper extends BaseMapper<TaskTransport> {

    /**
     * 扫描"预计时效偏离"的在途任务（《79》卡 H-2 / DSP-05 ETA）
     *
     * <p><b>为什么在这里裸写 SQL 并跳租户插件</b>：调用方是 dispatch 的 XXL 定时任务，
     * 属于"系统级扫描"，请求头里没有登录态也没有 tenantId，走多租户拦截器会拼出
     * {@code tenant_id = 0} 而恒查不到数据。所以此处显式 {@code @InterceptorIgnore(tenantLine = "true")}
     * 跨租户扫描，返回行携带 tenant_id，由上层（dispatch {@code etaDeviationScanTask}）逐条回填租户后再调下游——
     * netty 的 {@code iot_alarm_record} 由多租户插件补 tenant_id，上层不带上下文就会落成解析器回落值 0
     * （dev 实测曾出现 10 行 tenant_id=0 的脏数据）。</p>
     *
     * <p>判定口径：在途（status=2 PROCESSING）+ 尚未到达（actual_arrival_time 为空）
     * + 有计划到达时间且已早于"当前时间 − 阈值分钟"。只判时间维度，
     * 与偏航（DEVIATE_ROUTE，空间维度）不互相触发。</p>
     *
     * @param threshold 判定边界：plan_arrival_time 早于该时刻即算偏离
     * @param limit     单次扫描上限，防止大表一次全捞
     * @return 超期在途任务（按计划到达时间升序，最久的排最前）
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM work_task_transport "
            + "WHERE deleted = 0 AND status = 2 AND actual_arrival_time IS NULL "
            + "AND plan_arrival_time IS NOT NULL AND plan_arrival_time < #{threshold} "
            + "ORDER BY plan_arrival_time ASC LIMIT #{limit}")
    List<TaskTransport> selectEtaOverdue(@Param("threshold") LocalDateTime threshold,
                                         @Param("limit") int limit);

    /**
     * 查某车在 [from, to] 时间范围内的装/卸锚点候选任务（《93》§SPEC-3.6 / M7 第二批）。
     *
     * <p><b>口径</b>：装货锚点 = {@code actual_pick_up_time ?? plan_pick_up_time}，
     * 卸货锚点 = {@code actual_delivery_time ?? plan_delivery_time}；任一锚点落在区间内即命中。
     * 之所以不用状态码判定相位：work 的 {@code TransportTaskStatus} 只有
     * PENDING/PROCESSING/CONFIRM/COMPLETED/CANCELLED，没有 PICKUP/DELIVERED，
     * 状态码无法区分「去装」还是「去卸」（规格字面与代码不符，已在《93》记注）。</p>
     *
     * <p><b>为什么显式传 tenantId</b>：调用方是系统态（netty 消费者 / base 定时任务），
     * 没有网关注入的租户头，SQL 直接按租户过滤，避免回落 0 恒查空。</p>
     *
     * @param tenantId 租户ID
     * @param truckId  车辆ID
     * @param from     区间起（含）
     * @param to       区间止（含）
     * @return 命中任务（含两端地址坐标与四个时间列）
     */
    @Select("SELECT id, pickup_longitude, pickup_latitude, deliver_longitude, deliver_latitude, "
            + "plan_pick_up_time, actual_pick_up_time, plan_delivery_time, actual_delivery_time "
            + "FROM work_task_transport "
            + "WHERE deleted = 0 AND tenant_id = #{tenantId} AND truck_id = #{truckId} AND ("
            + "(plan_pick_up_time IS NOT NULL AND plan_pick_up_time BETWEEN #{from} AND #{to}) "
            + "OR (actual_pick_up_time IS NOT NULL AND actual_pick_up_time BETWEEN #{from} AND #{to}) "
            + "OR (plan_delivery_time IS NOT NULL AND plan_delivery_time BETWEEN #{from} AND #{to}) "
            + "OR (actual_delivery_time IS NOT NULL AND actual_delivery_time BETWEEN #{from} AND #{to}))")
    List<TaskTransport> selectStayAnchors(@Param("tenantId") Long tenantId,
                                          @Param("truckId") Long truckId,
                                          @Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);

    /**
     * 批量解析运输任务归属的订单号（《93》M7 收尾：停留点回填 related_order_id 的取数口径）。
     *
     * <p><b>链路</b>：{@code work_task_transport} --(work_transport_order_task)--> {@code work_transport_order}
     * --(order_id)--> {@code oms_order.order_no}。之所以落到订单号而不是订单主键：
     * 停留点表 {@code related_order_id} 列是 VARCHAR(32)，语义就是「关联订单号」
     * （见建表 SQL 注释），前端按订单号检索。</p>
     *
     * <p><b>为什么放 TaskTransportMapper</b>：跨模块只读 join 且要自带租户条件
     * （调用方是系统态，没有网关注入的租户头），与 {@link #selectStayAnchors} 同口径。
     * 不做 {@code @InterceptorIgnore}：显式拼 tenant_id，不走插件更可控。</p>
     *
     * @param tenantId 租户ID
     * @param taskIds  运输任务ID集合（非空）
     * @return 二元素数组列表：{@code [0]=task_id(Long), [1]=order_no(String)}；
     *         无命中的任务不出现在结果里（一个任务挂多张运单时取首行）
     */
    @Select("<script>"
            + "SELECT tt.task_id AS task_id, o.order_no AS order_no "
            + "FROM work_transport_order_task tt "
            + "JOIN work_transport_order wo ON wo.id = tt.transport_order_id "
            + "AND wo.deleted = 0 AND wo.tenant_id = #{tenantId} "
            + "JOIN oms_order o ON o.id = wo.order_id "
            + "AND o.deleted = 0 AND o.tenant_id = #{tenantId} "
            + "WHERE tt.tenant_id = #{tenantId} AND tt.deleted = 0 AND tt.task_id IN "
            + "<foreach collection='taskIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<Object[]> selectOrderNosByTaskIds(@Param("tenantId") Long tenantId,
                                           @Param("taskIds") java.util.Collection<Long> taskIds);
}
