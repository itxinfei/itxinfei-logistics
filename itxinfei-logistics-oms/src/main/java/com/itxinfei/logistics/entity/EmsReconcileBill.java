/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账账单实体（EMS-04 与快递渠道月度账单核对）
 */
package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * EMS 快递对账账单（EMS-04）
 *
 * <p>业务口径：网点/中心把快递渠道（承运方）出的月度账单导进来，逐票与本系统
 * {@code ems_intake_record}（收件即建运单）比对，差异分「仅账单」「仅系统」「重量差异」三类，
 * 人工处理完差异后确认 → 结算；账单本身只是核对载体，金额以渠道账单为准。</p>
 *
 * <p>状态机：0 待对账 → 1 已对账（导入即完成一次匹配）→ 2 已确认 → 3 已结算；4 已作废（可重新导入）。
 * 作废只保留账单头与原因、物理清空明细，避免占住「同渠道同账期」判重。</p>
 */
@Data
@TableName("ems_reconcile_bill")
public class EmsReconcileBill implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待对账（尚未匹配） */
    public static final int STATUS_PENDING = 0;
    /** 已对账（已完成匹配，待人工确认） */
    public static final int STATUS_RECONCILED = 1;
    /** 已确认 */
    public static final int STATUS_CONFIRMED = 2;
    /** 已结算 */
    public static final int STATUS_SETTLED = 3;
    /** 已作废 */
    public static final int STATUS_VOID = 4;

    /** 单号前缀：RC + yyyyMM + 三位序号 */
    public static final String BILL_NO_PREFIX = "RC";

    /** 作废 / 备注原因最大长度 */
    public static final int MAX_REASON_LENGTH = 200;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 租户ID（多租户插件补入） */
    private Long tenantId;

    /** 对账单号 RC+yyyyMM+3位序号 */
    private String billNo;

    /** 快递渠道编码（CourierProvider 的 code） */
    private String providerCode;

    /** 快递渠道名称快照 */
    private String providerName;

    /** 对账网点ID（可空：中心统一对账） */
    private Long stationId;

    /** 账期 yyyy-MM */
    private String billMonth;

    /** 账单票数 */
    private Integer totalCount;

    /** 账单金额合计 */
    private BigDecimal totalAmount;

    /** 命中系统运单数 */
    private Integer systemCount;

    /** 完全一致票数 */
    private Integer matchCount;

    /** 差异票数（含仅系统侧） */
    private Integer diffCount;

    /** 状态 0待对账 1已对账 2已确认 3已结算 4已作废 */
    private Integer status;

    /** 最近一次对账时间 */
    private LocalDateTime reconcileTime;

    private Long confirmBy;
    private LocalDateTime confirmTime;
    private Long settleBy;
    private LocalDateTime settleTime;
    private Long voidBy;
    private LocalDateTime voidTime;

    /** 作废原因 */
    private String voidReason;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
