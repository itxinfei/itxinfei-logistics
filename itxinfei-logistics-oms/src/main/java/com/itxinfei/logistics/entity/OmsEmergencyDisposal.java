package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 应急处置记录（《79》卡 H-7 / MON-01 批量回放 + 应急处置，FR-91/FR-95）
 *
 * <p><b>业务口径</b>：车辆在途突发故障/事故/货物异常时，调度在工作台一键建"应急处置单"，
 * 系统自动冻结当时的车辆定位与<b>装载货物清单快照</b>（照抄当时数据，不随后续改单变化），
 * 处置过程与结论留痕，事后可追溯"当时车上到底装了什么、车在哪、谁处理的"。</p>
 *
 * <p><b>为什么货物清单要存快照而不是每次 join 现查</b>：事故追责场景下，
 * 事后运单可能被改（改货量、拆单、作废），join 出来的就是"现在"而不是"当时"，
 * 证据链会断。快照存成文本，落库那一刻是什么就永远是什么。</p>
 */
@Data
@TableName("oms_emergency_disposal")
@Schema
public class OmsEmergencyDisposal implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 租户ID（多租户插件自动注入/过滤）
     */
    private Long tenantId;

    /**
     * 处置单号：ED + yyyyMMdd + 6 位序号，运营口头/群内沟通时用它指代
     */
    private String disposalNo;

    /**
     * 关联运输任务ID（可空：也可能是没派任务的车）
     */
    private Long transportTaskId;

    /**
     * 关联运单ID集合（逗号分隔快照，用于事后反查当时任务是哪几张运单）
     */
    private String transportOrderIds;

    /**
     * 车辆ID
     */
    private Long truckId;

    /**
     * 车牌号快照
     */
    private String truckPlate;

    /**
     * 司机ID（可空：未派司机/自提）
     */
    private Long driverId;

    /**
     * 司机姓名快照
     */
    private String driverName;

    /**
     * 突发时的车辆经度（BD09，管理端百度地图直用；取不到时为 NULL）
     */
    private BigDecimal longitude;

    /**
     * 突发时的车辆纬度（BD09）
     */
    private BigDecimal latitude;

    /**
     * 突发位置描述（如"G4 京港澳高速 K1234 附近"），定位失败时人工填
     */
    private String locationDesc;

    /**
     * 异常类型：BREAKDOWN 车辆故障 / ACCIDENT 交通事故 / CARGO_DAMAGE 货物破损 /
     * CARGO_LOST 货物丢失 / OTHER 其他
     */
    private String emergencyType;

    /**
     * 情况描述（现场口述/电话记录，FR-95 要求必须能还原事件经过）
     */
    private String description;

    /**
     * 装载货物清单快照（品名×件数×重量，一行一条）
     */
    private String cargoSummary;

    /**
     * 状态：0 待处置 / 1 处置中 / 2 已闭环 / 3 已取消
     */
    private Integer status;

    /**
     * 处置说明（闭环时必填：怎么处理的、货物怎么转运、损失多少）
     */
    private String handleRemark;

    /**
     * 处置人ID
     */
    private Long handlerId;

    /**
     * 处置人姓名快照
     */
    private String handlerName;

    /**
     * 闭环时间
     */
    private LocalDateTime handleTime;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
