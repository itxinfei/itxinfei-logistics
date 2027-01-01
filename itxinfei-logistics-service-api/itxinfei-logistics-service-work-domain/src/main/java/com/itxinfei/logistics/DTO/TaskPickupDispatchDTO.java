package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 取派件任务
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class TaskPickupDispatchDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * id
     */
    private Long id;

    /**
     * 关联订单id
     */
    private Long orderId;

    /**
     * 任务类型，1为取件任务，2为派件任务
     */
    private Integer taskType;

    /**
     * 任务状态，1为待执行（对应 待上门和须交接）、2为进行中（该状态暂不使用，属于保留状态）、3为待确认（对应 待妥投和须交件）、4为已完成、5为已取消
     */
    private Integer status;

    /**
     * 签收状态(1为已签收，2为拒收)
     */
    private Integer signStatus;

    /**
     * 网点ID
     */
    private Long orgId;

    /**
     * 快递员ID
     */
    private Long courierId;

    /**
     * 预计开始时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime estimatedStartTime;

    /**
     * 实际开始时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime actualStartTime;

    /**
     * 预计完成时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime estimatedEndTime;

    /**
     * 实际完成时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime actualEndTime;

    /**
     * 确认时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime confirmTime;

    /**
     * 取消时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime cancelTime;

    /**
     * 签收照片URL的JSON数组字符串，最多3张（与实体/表列同名，落库与聚合查询自动映射）
     */
    private String signPictures;

    /**
     * 手写签名图片URL
     */
    private String signSignature;

    /**
     * 签收备注/拒收原因（签收=备注，拒收 signStatus=2 时为拒收原因）
     */
    private String signRemark;

    /**
     * 签收经度（GCJ-02，选填；结构化追溯用）
     */
    private String signLng;

    /**
     * 签收纬度（GCJ-02，选填）
     */
    private String signLat;

    /**
     * 签收采集时间（移动端上报时刻，选填）
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime signTime;

    /**
     * 任务分配状态(1未分配2已分配3待人工分配)
     */
    private Integer assignedStatus;

    /**
     * 计划件数（C20 部分签收基准，选填）
     */
    private Integer planQuantity;

    /**
     * 实收件数（C20 部分签收，< planQuantity 判部分）
     */
    private Integer receivedCount;

    /**
     * 部分签收原因（C20）
     */
    private String partialReason;

    /**
     * 部分签收时间（C20）
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime partialSignTime;

    /**
     * 末端路线顺序号（1起，TSP/人工重排后写入；NULL=未排线）
     */
    private Integer routeSeq;

    /**
     * 末端路线预计到达时间（TSP 按顺序+行驶时长推算）
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime plannedArriveTime;

    /**
     * 备注
     */
    private String mark;

    /**
     * 任务创建时间
     */
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime createTime;

    /**
     * 页码
     */
    private Integer page;

    /**
     * 页尺寸
     */
    private Integer pageSize;

    /**
     * 发件人省份id（列表展示用，来源于订单区域，沿用 String 透传）
     */
    private String senderProvinceId;

    /**
     * 发件人城市id（列表展示用，来源于订单区域，沿用 String 透传）
     */
    private String senderCityId;

    /**
     * 发件人姓名
     */
    private String senderName;

    /**
     * 收件人省份id（列表展示用，来源于订单区域，沿用 String 透传）
     */
    private String receiverProvinceId;

    /**
     * 收件人城市id（列表展示用，来源于订单区域，沿用 String 透传）
     */
    private String receiverCityId;

    /**
     * 收件人姓名
     */
    private String receiverName;

    /**
     * id列表
     */
    private List<Long> ids;
    /**
     * orderId 列表
     */
    private List<Long> orderIds;

    /**
     * 快递员定位到任务地址（取件=寄件地 / 派件=收件地）的直线距离（米，DIS-01）。
     * 仅聚合层 {@code CourierMapper} 携带定位入参查询时回填；无定位或无订单坐标时为 null。
     */
    private Integer distanceMeters;
}
