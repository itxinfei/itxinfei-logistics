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
 * 对公转账到账登记与结算单核销（C18-POD-09，《133》AC-3）。
 *
 * <p>业务口径：财务录入对公银行回单（回单号同租户唯一，重复录款幂等返回），
 * 关联应收结算单后核销。状态机：{@link #STATUS_PENDING} → {@link #STATUS_CONFIRMED} /
 * {@link #STATUS_DISPUTED}，核销时同事务累加 {@code oms_settlement_order.settled_amount}；
 * 争议不计入核销金额，终态不可再改。</p>
 *
 * <p>多租户：表含 tenant_id，由 oms TenantLineInnerInterceptor 自动注入与过滤，实体不映射该列。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Data
@TableName("offline_payment_record")
public class OfflinePaymentRecord implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待核销 */
    public static final int STATUS_PENDING = 0;
    /** 已核销 */
    public static final int STATUS_CONFIRMED = 1;
    /** 有争议 */
    public static final int STATUS_DISPUTED = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 对公回单号（同租户唯一） */
    private String receiptNo;

    /** 付款方名称 */
    private String payerName;

    /** 到账金额（元） */
    private BigDecimal amount;

    /** 关联结算单 oms_settlement_order.id（核销时必填） */
    private Long settlementOrderId;

    /** 核销状态：0待核销 1已核销 2有争议 */
    private Integer status;

    /** 核销/争议操作人 sys_user.id */
    private Long confirmBy;

    /** 核销/争议时间 */
    private LocalDateTime confirmTime;

    /** 备注（置为有争议时必填原因） */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删（本功能不提供删除入口） */
    @TableLogic
    private Integer deleted;
}
