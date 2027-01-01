/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账明细实体（逐票比对结果）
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
 * EMS 快递对账明细（EMS-04）：一票一行。
 *
 * <p>差异判定（{@code diffType}）：</p>
 * <ol>
 *   <li>0 一致：账单运单在系统收件清单里能查到，且重量在容差内（{@link #WEIGHT_TOLERANCE_KG} 与 10% 取大）；</li>
 *   <li>1 仅账单：账单有、系统查不到该运单，多为串网点/非本网点运单，需人工核；</li>
 *   <li>2 仅系统：账期内本系统有收件记录、账单里没有，属渠道漏计费/待补收；</li>
 *   <li>3 重量差异：运单对上了但重量超容差，账单金额可能据此多收/少收。</li>
 * </ol>
 */
@Data
@TableName("ems_reconcile_item")
public class EmsReconcileItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 一致 */
    public static final int DIFF_MATCH = 0;
    /** 仅账单（系统无此运单） */
    public static final int DIFF_BILL_ONLY = 1;
    /** 仅系统（账单无此运单） */
    public static final int DIFF_SYSTEM_ONLY = 2;
    /** 重量差异 */
    public static final int DIFF_WEIGHT = 3;

    /** 待处理 */
    public static final int HANDLE_PENDING = 0;
    /** 已处理 */
    public static final int HANDLE_DONE = 1;
    /** 已忽略（差异可接受，不再跟踪） */
    public static final int HANDLE_IGNORED = 2;

    /** 重量容差下限(kg)：绝对差 ≤ 0.5kg 视为称重误差，不判差异 */
    public static final BigDecimal WEIGHT_TOLERANCE_KG = new BigDecimal("0.5");

    /** 重量容差比例：相对差 > 10% 也判差异（取与大者比较） */
    public static final BigDecimal WEIGHT_TOLERANCE_RATE = new BigDecimal("0.10");

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 租户ID（多租户插件补入） */
    private Long tenantId;

    /** 对账单ID ems_reconcile_bill.id */
    private Long billId;

    /** 运单号 */
    private String waybillNo;

    /** 账单重量(kg) */
    private BigDecimal billWeight;

    /** 账单金额（仅账单/系统侧无记录时为空） */
    private BigDecimal billAmount;

    /** 系统称重复核重量(kg) */
    private BigDecimal systemWeight;

    /** 系统件数 */
    private Integer systemPieceCount;

    /** 系统是否有该运单 0无 1有 */
    private Integer systemFound;

    /** 差异类型 0一致 1仅账单 2仅系统 3重量差异 */
    private Integer diffType;

    /** 处理状态 0待处理 1已处理 2已忽略 */
    private Integer handleStatus;

    /** 处理说明 */
    private String handleRemark;

    private Long handleBy;
    private LocalDateTime handleTime;

    private Long createBy;
    private LocalDateTime createTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
