package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 轨迹停留点（持久化到 iot_track_stay_point 表，《93》§SPEC-4.3/4.4）
 *
 * <p>由 {@code RabbitGpsTraceConsumer} 的滑动窗口识别后写入，或由 base 的
 * {@code StayPointArchiverJob} 夜间回填。tenant_id 不声明，由多租户插件
 * （{@code MybatisPlusConfig.IotTenantLineHandler}，不排除任何表）在 insert 补入、
 * select 追加条件——新增表只要带 tenant_id 列即自动纳入，无需改配置。</p>
 *
 * <p>坐标口径与轨迹主表一致：WGS84（§84）。duration_seconds 在停留持续期间是
 * 「截至当前最新点」的滚动值，不是最终值——停留结束不再刷新，所以运营看的时长
 * 是"最后一次上报窗口"的时长，极端情况（停留结束后再无任何上报）以最后一次为准。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("iot_track_stay_point")
public class StayPoint implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（雪花，由 MyBatis-Plus 生成） */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 车辆ID（对应 iot_truck_location.business_id） */
    private String truckId;

    /** 车牌号（冗余展示） */
    private String plate;

    /** 停留开始时间 */
    private LocalDateTime startTime;

    /** 停留结束时间（随窗口滚动刷新） */
    private LocalDateTime endTime;

    /** 停留时长（秒） */
    private Integer durationSeconds;

    /** 停留中心纬度（WGS84） */
    private Double centerLat;

    /** 停留中心经度（WGS84） */
    private Double centerLng;

    /** 停留类型：LOADING/UNLOADING/REST/SHORT_REST/FAULT/POSSIBLE_LOAD/UNKNOWN */
    private String stayType;

    /** 关联订单号 */
    private String relatedOrderId;

    /** 距网点≤500m 自动关联的站点ID */
    private Long relatedStationId;

    /** 命中规则码（R1_LOAD/R2_FAULT/R3_REST/R3_SHORT_REST/R4_POSSIBLE_LOAD/R9_UNKNOWN） */
    private String inferenceRule;

    /** 运营手动标注覆盖自动推断：0否 1是 */
    private Integer manualOverride;

    /** 逻辑删除：0未删 1已删（查询由插件自动追加 deleted=0） */
    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
