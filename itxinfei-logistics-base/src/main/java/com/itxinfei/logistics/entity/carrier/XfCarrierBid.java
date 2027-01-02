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
 * 承运商线路竞价报价（CAP-01 ④ 按线路/时效报价，调度择优）。
 *
 * <p>一行 = 某承运商对某条线路的一次报价；中标标记 {@code awarded} 同线路唯一，
 * 由服务层在事务内保证。创建口径见 {@code sql/V20270101_1100_carrier_bid.sql}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("base_carrier_bid")
public class XfCarrierBid implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：停用 */
    public static final int STATUS_DISABLED = 0;
    /** 状态：启用 */
    public static final int STATUS_ENABLED = 1;

    /** 未中标 */
    public static final int AWARDED_NO = 0;
    /** 已中标（同线路唯一） */
    public static final int AWARDED_YES = 1;

    /** 承诺时效上限（小时）：超过 30 天视为录入错误 */
    public static final int MAX_ESTIMATED_HOURS = 720;

    /** 计价单位：元/趟 */
    public static final int PRICE_UNIT_TRIP = 1;
    /** 计价单位：元/吨 */
    public static final int PRICE_UNIT_TON = 2;
    /** 计价单位：元/方 */
    public static final int PRICE_UNIT_VOLUME = 3;

    /** 计价单位名称；空或非法返回空串 */
    public static String priceUnitName(Integer unit) {
        if (unit == null) {
            return "";
        }
        switch (unit) {
            case PRICE_UNIT_TRIP:
                return "元/趟";
            case PRICE_UNIT_TON:
                return "元/吨";
            case PRICE_UNIT_VOLUME:
                return "元/方";
            default:
                return "";
        }
    }

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 线路ID（base_transport_line.id） */
    private Long lineId;

    /** 线路名称快照 */
    private String lineName;

    /** 承运商ID（base_carrier.id） */
    private Long carrierId;

    /** 承运商名称快照 */
    private String carrierName;

    /** 计价单位 1元/趟 2元/吨 3元/方（编辑不允许变更） */
    private Integer priceUnit;

    /** 报价（按 priceUnit 计价） */
    private BigDecimal price;

    /** 承诺时效（小时） */
    private BigDecimal estimatedHours;

    /** 报价生效日（含），空=不限（编辑清空需落 null） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate validFrom;

    /** 报价失效日（含），空=不限（编辑清空需落 null） */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate validTo;

    /** 状态 1启用 0停用 */
    private Integer status;

    /** 是否中标 0否 1是（同线路唯一，仅中标接口可改） */
    private Integer awarded;

    /** 中标时间 */
    private LocalDateTime awardTime;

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
