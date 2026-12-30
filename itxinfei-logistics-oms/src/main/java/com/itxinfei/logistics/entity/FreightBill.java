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
 * 客户运费账单（对账载体）—— P0-6b 应收对账闭环
 *
 * <p>按《21》§1.5：账单是对账载体，按 customer_id + 账期归集
 * {@link SettlementOrder}（应收、status∈{待对账,已对账}）生成；
 * <b>不建明细表</b>——明细即 oms_settlement_order 归集，避免双写。</p>
 *
 * <p>状态枚举（建表时已回写《07》§11.3）：
 * 0待确认 / 1已确认 / 2已核销 / 3已作废 / 4争议中。</p>
 *
 * <p>状态流转约束（《79》卡 D ③）：
 * <ul>
 *   <li>0待确认 → 1已确认 → 2已核销，为正常主链；</li>
 *   <li>0/1 可 → 3已作废（需财务主管权限 + 原因留痕，作废时释放其下结算单）；</li>
 *   <li>0/1 可 → 4争议中（原因必填，争议单不参与核销统计），争议解除回 1已确认；</li>
 *   <li>2已核销 与 3已作废 为终态，不可再流转。</li>
 * </ul>
 * </p>
 */
@Data
@TableName("oms_freight_bill")
public class FreightBill implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待确认（generate 落地态） */
    public static final int STATUS_PENDING = 0;
    /** 状态：已确认（confirm，结算单联动 0→1） */
    public static final int STATUS_CONFIRMED = 1;
    /** 状态：已核销（write-off，结算单联动 1→2） */
    public static final int STATUS_WRITTEN_OFF = 2;
    /** 状态：已作废（财务主管确认后作废，释放其下结算单，终态） */
    public static final int STATUS_VOIDED = 3;
    /** 状态：争议中（客户对金额有异议，暂停流转，不进核销统计） */
    public static final int STATUS_DISPUTED = 4;

    // ===== FEAT-014 账单类型与分项口径（用户 2026-12-18 拍板 A：附加费计入总额）=====

    /** 账单类型：应收（本期唯一值，预留应付/调整单） */
    public static final String BILL_TYPE_RECEIVABLE = "RECEIVABLE";

    /** 分项费用编码：取件费（对齐 oms_fee_item.fee_code） */
    public static final String ITEM_PICKUP = "PICKUP";
    /** 分项费用编码：派送费 */
    public static final String ITEM_DELIVERY = "DELIVERY";

    /**
     * ID
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 账单号（FB+雪花）
     */
    private String billNo;

    /**
     * 账单类型：RECEIVABLE 应收（本期唯一值，见 {@link #BILL_TYPE_RECEIVABLE}）
     */
    private String billType;

    /**
     * 对手方名称快照（客户名；oms 无会员查询能力，由 BFF 生成时带入，缺省=customerId）
     */
    private String counterparty;

    /**
     * 客户id（对齐 oms_settlement_order.settle_object_id，散客=GUEST）
     */
    private String customerId;

    /**
     * 账期开始
     */
    private LocalDate periodStart;

    /**
     * 账期结束
     */
    private LocalDate periodEnd;

    /**
     * 付款到期日（= 账期结束 + finance.bill.due-days，默认 30 天；客户端账单页按此提示账期）
     */
    private LocalDate dueDate;

    /**
     * 结算单数（归集的应收结算单条数）
     */
    private Integer orderCount;

    /**
     * 应收总额（= freightAmount + pickupAmount + deliveryAmount + valueAddedAmount；
     * 生成时按账单快照固化，账期内不随后续附加费变动而变）
     */
    private BigDecimal totalAmount;

    /** 基础运费分项（= Σ归集结算单 receivable_amount，与 oms_freight_detail.FREIGHT 同值） */
    private BigDecimal freightAmount;

    /** 取件费分项（Σ oms_order_fee fee_code=PICKUP） */
    private BigDecimal pickupAmount;

    /** 派送费分项（Σ oms_order_fee fee_code=DELIVERY） */
    private BigDecimal deliveryAmount;

    /** 其他增值/附加费分项（Σ oms_order_fee 其余 fee_code：燃油/超重/等待/过路/装卸/空返等） */
    private BigDecimal valueAddedAmount;

    /**
     * 状态：0待确认 1已确认 2已核销 3已作废 4争议中
     */
    private Integer status;

    /**
     * 确认时间：状态 0待确认 → 1已确认 时写入，是「对账工时」的终点
     * （口径《55》附录 B.1.1：工时 = 账单创建 → 确认时长）。
     */
    private LocalDateTime confirmTime;

    /** 对账结论快照时间（与 confirmTime 同刻，供度量按日落日） */
    private LocalDateTime reconcileTime;

    /** 对账差异额快照：账单应收 − Σ结算单应收 − 当前附加费（确认时计算并落库） */
    private BigDecimal diffAmount;

    /** 对账是否有差异：0无 1有；NULL=未产生对账结论（历史数据，不计入分母） */
    private Integer diffFlag;

    /** 作废操作人id（作废接口的登录人，需财务主管权限） */
    private Long voidBy;

    /** 作废时间 */
    private LocalDateTime voidTime;

    /** 作废原因（必填，审核留痕，对外可查） */
    private String voidReason;

    /** 争议原因（争议期间账单不参与核销统计） */
    private String disputeReason;

    /** 账期毛利差异原因（{@link FreightBillDiffReason} 枚举名，白名单校验） */
    private String diffReason;

    /** 差异补充说明（人工填写，最多 200 字） */
    private String diffNote;

    // ===== 月结锁定与反锁留痕（《139》D-71② A 钱路闭环，m1=独立标志位）=====

    /** 锁定状态：未锁定 */
    public static final int LOCK_STATUS_UNLOCKED = 0;
    /** 锁定状态：已锁定（该账期视为已关账，改变金额或推进收款状态的写动作一律拒绝，须反锁后再改） */
    public static final int LOCK_STATUS_LOCKED = 1;

    /** 锁定状态：0未锁 1已锁；历史行默认 0，不追溯改写 */
    private Integer lockStatus;

    /** 锁定操作人id */
    private Long lockBy;

    /** 锁定时间 */
    private LocalDateTime lockTime;

    /** 最近一次反锁操作人id */
    private Long unlockBy;

    /** 最近一次反锁时间 */
    private LocalDateTime unlockTime;

    /** 最近一次反锁原因（必填，最多 200 字，留痕） */
    private String unlockReason;

    /**
     * 备注
     */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /**
     * 逻辑删除：0 未删 1 已删
     */
    @TableLogic
    private Integer deleted;
}
