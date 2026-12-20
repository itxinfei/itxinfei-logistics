package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 费率卡（FEAT-004）—— 平台级标准费率，客户协议价之外、默认规则之上
 *
 * <p>一次配置多处生效：按「目的城市/区县 + 业务日期」圈定适用范围，明细由
 * {@link RateCardItem} 承载基础运费重量段与附加费分项。</p>
 *
 * <p>计价优先级：客户协议价 &gt; 费率卡 &gt; Drools 默认规则。命中后
 * {@code price_basis=RATE_CARD}、{@code rule_version=CARD:{cardNo}}；旧单不受影响，
 * 仍按下单时的快照价与已落库金额。</p>
 */
@Data
@TableName("oms_rate_card")
public class RateCard implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：草稿（不计价） */
    public static final int STATUS_DRAFT = 1;
    /** 状态：已发布（参与计费） */
    public static final int STATUS_PUBLISHED = 2;
    /** 状态：已停用（不再参与计费） */
    public static final int STATUS_DISABLED = 3;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 费率卡编号（业务唯一，如 RC20261220001） */
    private String cardNo;

    /** 费率卡名称 */
    private String cardName;

    /** 收件城市ID（dict_area.id，空=不限） */
    private String receiverCityId;

    /** 收件区县ID（dict_area.id，空=该市全部） */
    private String receiverCountyId;

    /** 生效日期（含） */
    private LocalDate effectiveFrom;

    /** 失效日期（含，空=长期有效） */
    private LocalDate effectiveTo;

    /** 状态：1草稿 2已发布 3已停用 */
    private Integer status;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
