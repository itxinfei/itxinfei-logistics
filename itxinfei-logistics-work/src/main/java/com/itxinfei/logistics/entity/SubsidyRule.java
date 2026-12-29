package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 补贴规则 —— 111 村级按件补贴结算（《111》§SPEC-3，口径 2026-12-22/12-24 拍板）。
 *
 * <p>本期只启用 {@link #TYPE_PER_PIECE}（按件）：金额 = 单件金额 × 当月妥投件数；
 * 按重/按里程/包干三类保留枚举，月结计算不参与。命中逻辑见
 * {@code SubsidySettlementServiceImpl}：先取 {@code sys_org.subsidy_rule_id} 指定规则，
 * 未指定再匹配通用规则（层级+经营性质相容且在生效期内）。</p>
 *
 * <p>互斥：同租户下「层级相容 + 经营性质相容 + 生效期重叠」的两条按件规则不允许并存，
 * 保存/启用时由应用层校验（区间重叠无法用唯一键表达）。网点指定规则是个别约定，
 * 优先于通用规则且不参与互斥校验。</p>
 */
@Data
@TableName("subsidy_rule")
public class SubsidyRule implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 按件（本期唯一启用） */
    public static final int TYPE_PER_PIECE = 1;
    /** 按重（远期预留，不参与本期计算） */
    public static final int TYPE_PER_WEIGHT = 2;
    /** 按里程（远期预留，不参与本期计算） */
    public static final int TYPE_PER_DISTANCE = 3;
    /** 包干（远期预留，不参与本期计算） */
    public static final int TYPE_MONTHLY_LUMP = 4;

    /** 适用层级：全部 */
    public static final int LEVEL_ALL = 0;
    /** 适用层级：县级（对齐 sys_org.level） */
    public static final int LEVEL_COUNTY = 1;
    /** 适用层级：镇级 */
    public static final int LEVEL_TOWN = 2;
    /** 适用层级：村级 */
    public static final int LEVEL_VILLAGE = 3;

    /** 适用经营性质：全部 */
    public static final int ORG_TYPE_ALL = 0;
    /** 自营（对齐 sys_org.biz_mode） */
    public static final int BIZ_MODE_SELF = 1;
    /** 加盟 */
    public static final int BIZ_MODE_FRANCHISE = 2;
    /** 合作自提点 */
    public static final int BIZ_MODE_PARTNER = 3;
    /** 自提柜 */
    public static final int BIZ_MODE_LOCKER = 4;
    /** 快递代收点 */
    public static final int BIZ_MODE_AGENCY = 5;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 规则名 */
    private String name;

    /** 补贴类型 1按件 2按重 3按里程 4包干；本期只启用 1 */
    private Integer subsidyType;

    /** 单件金额（元/件） */
    private BigDecimal amount;

    /** 币种 */
    private String currency;

    /** 月度最低妥投件数门槛，低于不出结算单 */
    private Integer minCount;

    /** 适用层级 0全部 1县 2镇 3村 */
    private Integer stationLevel;

    /** 适用经营性质 0全部 1~5（对齐 sys_org.biz_mode） */
    private Integer orgType;

    /** 生效起（含） */
    private LocalDate effectiveFrom;

    /** 生效止（含）；空=长期有效 */
    private LocalDate effectiveTo;

    /** 是否启用 0否 1是 */
    private Integer enabled;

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
