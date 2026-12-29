package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * GPS/人工告警记录（持久化到 iot_alarm_record 表）
 *
 * <p>alarm_type 为数字枚举，码表见 {@link com.itxinfei.logistics.enums.AlarmTypeEnum}：
 * 1超速 2长时停留 3偏离路线 4车辆离线，人工上报 10-16。
 * tenant_id 不声明，由多租户插件在 insert 时补入。</p>
 */
@Data
@TableName("iot_alarm_record")
public class AlarmRecord implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 告警类型（数字码见 AlarmTypeEnum）
     */
    private Integer alarmType;

    /**
     * 运输任务id
     */
    private Long transportTaskId;

    /**
     * 车辆id
     */
    private Long truckId;

    /**
     * 司机/快递员id
     */
    private Long driverId;

    /**
     * 上报人名称（人工上报时取自登录态，display-only，历史行回填）
     */
    private String reporterName;

    /**
     * 车牌号（display-only：查询时按 truckId 富化，itxinfei-logistics-base 不可用时为 null，前端回落显示 truckId；
     * 非持久化列，勿写入 SQL）
     */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String truckPlate;

    /**
     * 告警点经度（WGS84）
     *
     * <p>2026-12-29 订正注释：原写 BD09 与实况不符——{@code RabbitGpsTraceConsumer} 统一把上报坐标
     * 反解成 WGS84 落库（与轨迹表、网点档案同口径）。展示层用百度地图标点时再转 BD09。</p>
     */
    private BigDecimal longitude;

    /**
     * 告警点纬度（WGS84，口径同 {@link #longitude}）
     */
    private BigDecimal latitude;

    /**
     * 电子围栏id（base_org_scope.id / base_courier_scope.id，仅 ENTER_FENCE/EXIT_FENCE 有值）
     *
     * <p>去重维度之一：同一辆车对同一围栏的「进入」在未处理期间只记一条；不区分围栏会导致
     * 一次进场后 10 分钟内第二次进场被幂等吞掉。</p>
     */
    private Long fenceId;

    /**
     * 告警内容
     */
    private String alarmContent;

    /**
     * 告警时间
     */
    private LocalDateTime alarmTime;

    /**
     * 处理状态: 0未处理 1已处理
     */
    private Integer status;

    /**
     * 处理人用户id（取自 Sa-Token loginId，对应 sys_user.id）
     */
    private Long handlerId;

    /**
     * 处理人名称（取自 itxinfei-logistics-auth 登录时写入的 token-session name）
     */
    private String handlerName;

    /**
     * 处理时间
     */
    private LocalDateTime handleTime;

    /**
     * 处理说明/处置动作
     */
    private String handleRemark;

    /**
     * 入库时间
     */
    private LocalDateTime createTime;
}
