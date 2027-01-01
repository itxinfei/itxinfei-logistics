package com.itxinfei.logistics.entity.routemonthly;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 承运商固定路线包月核销明细（FTL-02）：一趟配载方案一行。
 *
 * <p>唯一键 {@code uk(tenant_id, load_plan_id)} 保证一趟只能被结算一次；
 * 核销单作废时物理删除本单明细，把趟次释放回去重新归集。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("work_carrier_route_monthly_bill_detail")
public class WorkCarrierRouteMonthlyBillDetail implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 超趟标记：含在趟次内 */
    public static final int NOT_EXCESS = 0;
    /** 超趟标记：超趟加收 */
    public static final int EXCESS = 1;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 核销单ID */
    private Long billId;

    /** 配载方案ID（一趟） */
    private Long loadPlanId;

    /** 配载方案号快照 */
    private String planNo;

    /** 车辆ID快照 */
    private Long truckId;

    /** 计划发车时间（归集依据） */
    private LocalDateTime departTime;

    /** 本期趟次序号（按发车时间升序，1 起） */
    private Integer tripSeq;

    /** 是否超趟 0含趟内 1超趟 */
    private Integer excessFlag;

    /** 本趟计费金额（含趟内=0，超趟=单价） */
    private BigDecimal amount;

    private LocalDateTime createTime;
}
