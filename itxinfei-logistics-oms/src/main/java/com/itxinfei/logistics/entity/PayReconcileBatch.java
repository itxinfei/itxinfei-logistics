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
 * 渠道对账批次（PAY-04，《138》）。
 *
 * <p>一次渠道账单文件导入生成一个批次，批次下挂逐笔明细
 * （{@link PayReconcileDetail}），差异清单＝明细中匹配结果不为「已匹配」的行。</p>
 *
 * <p>口径提醒（D-65 + Q-X46）：真实支付渠道挂起，本表只承载「文件已导入、差异已人工核对登记」，
 * 不代表资金到账或已原路退回；核销复用已有线下/对公入口（POD-09），本表不新增资金动作。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@TableName("pay_reconcile_batch")
public class PayReconcileBatch implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待核对 */
    public static final int STATUS_PENDING = 0;

    /** 状态：已核对（终态） */
    public static final int STATUS_CONFIRMED = 1;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 对账批次号 RC+yyyyMMdd+4位日序号
     */
    private String batchNo;

    /**
     * 对账日期（T+1 对应的业务日）
     */
    private LocalDate reconcileDate;

    /**
     * 对账渠道 wechat/alipay/mock（统一小写归一化后写入）
     */
    private String channel;

    /**
     * 上传的原始账单文件名（展示用）
     */
    private String fileName;

    /**
     * 渠道账单流水条数
     */
    private Integer totalCount;

    /**
     * 渠道账单总金额（元）
     */
    private BigDecimal totalAmount;

    /**
     * 匹配成功条数
     */
    private Integer matchedCount;

    /**
     * 差异条数
     */
    private Integer diffCount;

    /**
     * 状态 0/1，见枚举 PayReconcileBatchStatus
     */
    private Integer status;

    /**
     * 确认核对人 sys_user.id
     */
    private Long confirmBy;

    /**
     * 确认核对时间
     */
    private LocalDateTime confirmTime;

    /**
     * 备注（差异处理结论摘要）
     */
    private String remark;

    /**
     * 导入操作人（解密后 userId）
     */
    private Long createBy;

    private LocalDateTime createTime;

    /**
     * 更新人（解密后 userId）
     */
    private Long updateBy;

    private LocalDateTime updateTime;

    /**
     * 逻辑删除：0未删 1已删
     */
    @TableLogic
    private Integer deleted;
}
