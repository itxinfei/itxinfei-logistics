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
 * 加油/ETC 成本票据（C23，《133》AC-6）。
 *
 * <p>采集来源＝手工登记或 Excel 批量导入；审核通过后经 work 模块 {@code CostFeign.save}
 * 同事务回写 {@code work_task_cost}（GAS→FUEL、ETC→TOLL、其余→OTHER）。
 * 无关联趟次的票据审核通过后先置「待归集」，补关联趟次再回写。</p>
 *
 * <p>状态枚举真源《07》：审核态 {@code cost_status}=PENDING/APPROVED/REJECTED（字符串），
 * 票据类型 {@code cost_type}=GAS/ETC/PICKUP/TIME_SLOT/OTHER。{@code tenant_id} 不映射，
 * 由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Data
@TableName("cost_expense")
public class CostExpense implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 票据类型：油费 */
    public static final String TYPE_GAS = "GAS";
    /** 票据类型：ETC 通行费 */
    public static final String TYPE_ETC = "ETC";
    /** 票据类型：取件费 */
    public static final String TYPE_PICKUP = "PICKUP";
    /** 票据类型：时段费 */
    public static final String TYPE_TIME_SLOT = "TIME_SLOT";
    /** 票据类型：其他 */
    public static final String TYPE_OTHER = "OTHER";

    /** 审核态：待审核 */
    public static final String STATUS_PENDING = "PENDING";
    /** 审核态：已通过 */
    public static final String STATUS_APPROVED = "APPROVED";
    /** 审核态：已驳回 */
    public static final String STATUS_REJECTED = "REJECTED";

    /** 归集态：待归集（审核通过但无趟次，或回写尚未完成） */
    public static final String COLLECT_PENDING = "PENDING";
    /** 归集态：已回写 work_task_cost */
    public static final String COLLECT_DONE = "COLLECTED";
    /** 归集态：无需归集（已驳回） */
    public static final String COLLECT_SKIPPED = "SKIPPED";

    /** 来源：手工登记 */
    public static final String SOURCE_MANUAL = "MANUAL";
    /** 来源：Excel 批量导入 */
    public static final String SOURCE_EXCEL = "EXCEL";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 票据/流水号（同租户唯一幂等键；无单号时后端生成 AUTO- 键） */
    private String billNo;

    /** 车牌（导入/登记文本，冗余便于筛选） */
    private String plateNo;

    /** 车辆ID（可空） */
    private Long truckId;

    /** 司机ID（可空） */
    private Long driverId;

    /** 司机姓名（导入文本冗余） */
    private String driverName;

    /** 关联趟次 work_task_transport.id；空＝审核通过后待归集 */
    private Long taskTransportId;

    /** 票据类型 GAS/ETC/PICKUP/TIME_SLOT/OTHER */
    private String costType;

    /** 票据金额（元） */
    private BigDecimal amount;

    /** 费用发生时间 */
    private LocalDateTime expenseTime;

    /** 票据照片/凭证URL（可空） */
    private String photoUrl;

    /** 来源 MANUAL / EXCEL */
    private String source;

    /** 审核态 PENDING/APPROVED/REJECTED */
    private String status;

    /** 审核人 */
    private Long approveId;

    /** 审核时间 */
    private LocalDateTime approveTime;

    /** 审核备注（驳回原因必填） */
    private String approveRemark;

    /** 归集态 PENDING/COLLECTED/SKIPPED */
    private String collectStatus;

    /** 回写生成的 work_task_cost.id（幂等标记） */
    private Long taskCostId;

    /** 登记备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
