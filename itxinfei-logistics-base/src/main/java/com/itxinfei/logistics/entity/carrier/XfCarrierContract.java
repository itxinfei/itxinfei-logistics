package com.itxinfei.logistics.entity.carrier;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 承运商合同台账（CAP-01 合同到期预警）。
 *
 * <p>一行 = 某承运商签署的一份合同；合同编号租户内唯一；同一承运商「履行中」合同的
 * 有效期区间不得重叠。新增/编辑/终止后由服务层把当前有效合同摘要回写到
 * {@code base_carrier.contract_no / contract_expiry}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("base_carrier_contract")
public class XfCarrierContract implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：已终止 */
    public static final int STATUS_TERMINATED = 0;
    /** 状态：履行中 */
    public static final int STATUS_ACTIVE = 1;

    /** 合同编号长度上限 */
    public static final int MAX_NO_LENGTH = 64;
    /** 合同名称长度上限 */
    public static final int MAX_NAME_LENGTH = 128;
    /** 终止原因长度上限 */
    public static final int MAX_REASON_LENGTH = 255;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 承运商ID（base_carrier.id） */
    private Long carrierId;

    /** 合同编号（租户内唯一） */
    private String contractNo;

    /** 合同名称（编辑清空需落 null） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String contractName;

    /** 签订日期（编辑清空需落 null） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate signDate;

    /** 合同生效日（含） */
    private LocalDate startDate;

    /** 合同到期日（含） */
    private LocalDate endDate;

    /** 合同金额（元，编辑清空需落 null） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private BigDecimal amount;

    /** 状态 1履行中 0已终止（只允许由终止接口改） */
    private Integer status;

    /** 终止原因 */
    private String terminateReason;

    /** 终止时间 */
    private LocalDateTime terminateTime;

    /** 备注（编辑清空需落 null） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
