package com.itxinfei.logistics.mapper.truck;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.truck.XfTruck;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 车辆信息表 Mapper 接口
 */
@Mapper
public interface XfTruckMapper extends BaseMapper<XfTruck> {

    /**
     * 更新车辆在线状态与心跳时间。
     *
     * <p>由 itxinfei-logistics-netty 收到 GPS 上报后经 Feign 调用。businessId 语义为车辆主键 id
     * （种子数据 device_gps_id 全为 NULL，旧 SQL 按 device_gps_id 匹配永远命中 0 行）。
     * 走当前租户隔离，租户插件自动追加 tenant_id 条件。</p>
     *
     * @param truckId       车辆主键 id（上报 businessId）
     * @param heartbeatTime 心跳时间
     * @return 受影响行数
     */
    @Update("UPDATE base_truck SET online_status = 1, last_heartbeat_time = #{heartbeatTime} " +
            "WHERE id = #{truckId} AND status = 1 AND deleted = 0")
    int updateHeartbeat(@Param("truckId") Long truckId,
                        @Param("heartbeatTime") LocalDateTime heartbeatTime);

    /**
     * 批量将心跳超时车辆置为离线。
     *
     * <p>由 itxinfei-logistics-netty 定时任务经 Feign 调用，需跨所有租户扫描，故用
     * {@link InterceptorIgnore} 关闭租户条件；只处理未删除的正常车辆。</p>
     *
     * @param threshold 心跳超时阈值
     * @return 受影响行数
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("UPDATE base_truck SET online_status = 0 " +
            "WHERE status = 1 AND online_status = 1 AND deleted = 0 " +
            "AND (last_heartbeat_time IS NULL OR last_heartbeat_time < #{threshold})")
    int markOfflineByHeartbeat(@Param("threshold") LocalDateTime threshold);

    /**
     * 批量取车辆 id → 车牌号（证照提醒扫描跨租户用）。
     *
     * <p>扫描 Job 需按租户上下文逐条处理，无法用单条 SQL 带条件批量查，
     * 故关闭租户插件、一次取回全部未删除车辆，调用方自行按 tenant_id 分组。</p>
     *
     * @return 未删除车辆（仅 id / licensePlate / tenantId 有值）
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT id, tenant_id, license_plate FROM base_truck WHERE deleted = 0")
    List<XfTruck> selectIdAndPlateAll();

    /**
     * 更新车辆<b>任务态</b>（《79》卡 H-6 / CAP-02）。
     *
     * <p><b>为什么另开 task_status 而不是复用 online_status</b>：
     * online_status 是"设备在线"维度，由 GPS 心跳写（上报置 1、超时扫描置 0）；
     * 任务态是"这车是否正在执行运输任务"维度，由 work 域任务流转写。
     * 两者会同时改变（车在跑任务时既在线又在任务中），混写一个字段会互相覆盖——
     * 心跳扫描把任务中的车置 0、或任务结束把在线车置 0，都会让调度看到错误的车况。</p>
     *
     * <p>走当前租户隔离（work 的 Feign 调用带 tenantId 头），只改未删除车辆。</p>
     *
     * @param truckId    车辆主键 id
     * @param taskStatus 任务态：1 任务中 / 0 空闲
     * @return 受影响行数（0 表示车辆不存在或已删除，属正常跳过）
     */
    @Update("UPDATE base_truck SET task_status = #{taskStatus} WHERE id = #{truckId} AND deleted = 0")
    int updateTaskStatus(@Param("truckId") Long truckId,
                         @Param("taskStatus") Integer taskStatus);

    /**
     * 更新车辆<b>故障态</b>（CAP-02 / C14b）。
     *
     * <p>只改 fault 一列，避免实体上带 FieldStrategy.ALWAYS 的选填字段被顺带置 null；
     * 与 status（档案启停）互不干扰。走当前租户隔离，只改未删除车辆。</p>
     *
     * @param truckId 车辆主键 id
     * @param fault   故障态：0 无故障 / 1 故障中
     * @return 受影响行数（0 表示车辆不存在或已删除，属正常跳过）
     */
    @Update("UPDATE base_truck SET fault = #{fault} WHERE id = #{truckId} AND deleted = 0")
    int updateFault(@Param("truckId") Long truckId, @Param("fault") Integer fault);
}
