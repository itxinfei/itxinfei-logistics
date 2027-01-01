package com.itxinfei.logistics.vo.dispatch;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 配载方案列表行视图（C8《77》§9.1）
 *
 * <p>WORK 分页只回 id，名称由 BFF 批量补齐（线路/车次/车牌/司机/起止机构），避免逐行远程查询。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class LoadPlanListVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 方案 id */
    private Long id;

    /** 配载方案号 */
    private String planNo;

    /** 运输任务号 */
    private Long taskId;

    /** 调度分类 id */
    private Long classifyId;

    /** 线路名称 */
    private String transportLineName;

    /** 车次名称 */
    private String tripsName;

    /** 车牌号 */
    private String licensePlate;

    /** 车型名称 */
    private String truckTypeName;

    /** 司机姓名 */
    private String driverName;

    /** 起始机构名称 */
    private String startOrgName;

    /** 目的机构名称 */
    private String endOrgName;

    /** 状态 1待人工 2已确认 3装车中 4已封签 5已卸车 6已取消 */
    private Integer status;

    /** 来源 1自动调度 2人工调度 */
    private Integer source;

    /** 装载状态 1空载 2半载 3满载 */
    private Integer loadingStatus;

    /** 计划件数 */
    private Integer plannedQuantity;

    /** 计划重量 kg */
    private BigDecimal plannedWeight;

    /** 计划体积 m³ */
    private BigDecimal plannedVolume;

    /** 已装件数 */
    private Integer loadedQuantity;

    /** 已装重量 kg */
    private BigDecimal loadedWeight;

    /** 已装体积 m³ */
    private BigDecimal loadedVolume;

    /** 载重利用率 % */
    private BigDecimal weightUtilization;

    /** 容积利用率 % */
    private BigDecimal volumeUtilization;

    /** 封签号 */
    private String sealNo;

    /** 计划发车时间 */
    private String planDepartureTime;

    /** 待人工/异常原因（非空即有异常） */
    private String failReason;

    /** 备注 */
    private String remark;

    /** 创建时间 */
    private String createTime;
}
