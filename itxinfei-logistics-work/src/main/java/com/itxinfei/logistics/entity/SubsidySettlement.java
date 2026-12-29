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
 * 补贴月结结果头 —— 111（《111》§SPEC-3.2）。
 *
 * <p>按「网点 × 账期」生成：妥投件数来自 {@code work_pickup_dispatch_task}
 * （task_type=2 派件、status=4 已完成、sign_status=1 已签收、actual_end_time 落账期），
 * 金额 = 单件金额 × 件数；未达规则 min_count 不出单（日志留痕）。</p>
 *
 * <p>幂等：唯一键 uk_subsidy_org_month(tenant_id, org_id, stat_month)；重算先软删同月同网点
 * 旧头+旧明细再整体重插，重复触发不重复累加。</p>
 */
@Data
@TableName("subsidy_settlement")
public class SubsidySettlement implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待审 */
    public static final int STATUS_PENDING = 0;
    /** 已审 */
    public static final int STATUS_AUDITED = 1;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 结算单号 BT+yyyyMM+序号 */
    private String settleNo;

    /** 网点ID（sys_org.id） */
    private Long orgId;

    /** 命中规则ID（subsidy_rule.id） */
    private Long ruleId;

    /** 账期 yyyy-MM */
    private String statMonth;

    /** 当月妥投件数 */
    private Integer pieceCount;

    /** 单件金额快照（规则.amount） */
    private BigDecimal unitAmount;

    /** 补贴金额 = 单件金额 × 妥投件数 */
    private BigDecimal amount;

    /** 状态 0待审 1已审 */
    private Integer status;

    /** 审核备注 */
    private String auditRemark;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
