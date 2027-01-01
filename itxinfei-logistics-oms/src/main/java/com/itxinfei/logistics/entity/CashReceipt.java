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
 * 线下现金收款登记（C18，《117》卡 A-1 / 《96》§SPEC-3）。
 *
 * <p>业务口径：司机送货现场收现金后在司机端上报，必传收款凭证照片，财务在管理端核对。
 * 状态机：{@link #STATUS_PENDING} → {@link #STATUS_CONFIRMED}（确认）/
 * {@link #STATUS_DISPUTED}（有争议，争议必须填写原因）；确认后不可再改。</p>
 *
 * <p>多租户：表含 tenant_id，由 oms 的 TenantLineInnerInterceptor 自动注入与过滤
 * （同 {@link ReceiptSuspense}），实体不映射该列。一单一笔有效登记，order_id 唯一，
 * 司机重复上报幂等返回既有记录而非新建。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@Data
@TableName("cost_cash_receipt")
public class CashReceipt implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待核对 */
    public static final int STATUS_PENDING = 0;
    /** 已确认 */
    public static final int STATUS_CONFIRMED = 1;
    /** 有争议 */
    public static final int STATUS_DISPUTED = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 订单ID oms_order.id */
    private Long orderId;

    /** 上报司机 sys_user.id（取登录态，不信任前端入参） */
    private Long driverId;

    /** 现金收款金额（元） */
    private BigDecimal amount;

    /** 收款凭证照片URL（必传，走文件服务） */
    private String photoUrl;

    /** 核对状态：0待核对 1已确认 2有争议 */
    private Integer status;

    /** 核对人（财务）sys_user.id */
    private Long confirmBy;

    /** 核对时间 */
    private LocalDateTime confirmTime;

    /** 核对备注（置为有争议时必填原因） */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删（本功能不提供删除入口） */
    @TableLogic
    private Integer deleted;
}
