package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单
 */
@Data
@TableName("oms_order")
@Schema
public class Order implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 计价依据：命中客户价格协议价 */
    public static final String PRICE_BASIS_AGREEMENT = "AGREEMENT";

    /** 计价依据：默认计费规则引擎 */
    public static final String PRICE_BASIS_RULE = "RULE";

    /** 计价依据：平台费率卡（FEAT-004；优先级＝客户协议价 &gt; 费率卡 &gt; 默认规则） */
    public static final String PRICE_BASIS_RATE_CARD = "RATE_CARD";

    /** 回落原因：客户有协议但未命中（过期/未生效/重量段不符） */
    public static final String FALLBACK_AGREEMENT_NOT_MATCHED = "AGREEMENT_NOT_MATCHED";

    /** 回落原因：协议匹配过程异常，fail-open 走默认规则 */
    public static final String FALLBACK_AGREEMENT_ERROR = "AGREEMENT_ERROR";

    /** 内部诊断用：客户无协议（不落库，正常规则计价不记回落） */
    public static final String FALLBACK_NO_AGREEMENT = "NO_AGREEMENT";

    /**
     * 订单ID（雪花，即业务单号）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;


    /**
     * 订单号（展示用，可与id同值）
     */
    private String orderNo;

    /**
     * 外部单号（批量导入幂等键，FEAT-002；同租户唯一 uk_tenant_external_no，可为空）
     */
    private String externalNo;

    /**
     * 快递承运商编码（111 §SPEC-2.3：决定电子面单走哪个渠道，如 SF / YTO；空=默认渠道）
     */
    private String carrierCode;

    /**
     * 订单类型，1同城 2城际
     */
    private Integer orderType;

    /**
     * 取件类型，1网点自寄 2上门取件
     */
    private Integer pickupType;

    /**
     * 订单状态（紧凑码 1~12，见 OrderStatus 枚举与 04_oms.sql 文件头映射）
     */
    private Integer status;

    /**
     * 下单会员ID
     */
    private Long memberId;

    /**
     * 寄件人
     */
    private String senderName;

    /**
     * 寄件人电话
     */
    private String senderPhone;

    /**
     * 寄件省ID
     */
    private Integer senderProvinceId;

    /**
     * 寄件市ID
     */
    private Integer senderCityId;

    /**
     * 寄件区县ID
     */
    private Integer senderCountyId;

    /**
     * 寄件乡镇（dict_area.id，level=3；可空）
     */
    private Integer senderTownId;

    /**
     * 寄件村（dict_area.id，level=4；可空；Long 对齐 bigint 主键）
     */
    private Long senderVillageId;

    /**
     * 寄件详细地址
     */
    private String senderAddress;

    /**
     * 寄件地址簿ID
     */
    private Long senderAddressId;

    /**
     * 收件人
     */
    private String receiverName;

    /**
     * 收件人电话
     */
    private String receiverPhone;

    /**
     * 收件省ID
     */
    private Integer receiverProvinceId;

    /**
     * 收件市ID
     */
    private Integer receiverCityId;

    /**
     * 收件区县ID
     */
    private Integer receiverCountyId;

    /**
     * 收件乡镇（dict_area.id，level=3；可空）
     */
    private Integer receiverTownId;

    /**
     * 收件村（dict_area.id，level=4；可空；Long 对齐 bigint 主键）
     */
    private Long receiverVillageId;

    /**
     * 收件详细地址
     */
    private String receiverAddress;

    /**
     * 收件地址簿ID
     */
    private Long receiverAddressId;

    /**
     * 当前所属网点ID
     */
    private Long currentOrgId;

    /**
     * 付款方式，1预付 2到付
     */
    private Integer paymentMethod;

    /**
     * 投递方式，1送上门 2自提点自取（《07》§2.5 OrderDeliveryMode；可空，NULL 视为 1）
     */
    private Integer deliveryMode;

    /**
     * 自提点组织ID（sys_org.id，org_type=5 PICKUP_POINT）；仅 delivery_mode=2 使用，可空
     */
    private Long pickupOrgId;

    /**
     * 入自提点时间（VLG-03）：delivery_mode=2 且快递员已入库时写入；「待自取」派生档依据
     */
    private LocalDateTime pickupArriveTime;

    /**
     * 入自提点操作员ID（sys_user.id，VLG-03）
     */
    private String pickupOperatorId;

    /**
     * 自取核销时间（VLG-03）：客户在自提点确认取件后写入，同时订单 9→10
     */
    private LocalDateTime pickupVerifyTime;

    /**
     * 自取核销人ID（sys_user.id，VLG-03）
     */
    private String pickupVerifierId;

    /**
     * 自提取件码（入自提点时生成，6 位数字；VLG-03）
     */
    private String pickupCode;

    /**
     * 取件时段 code（C24 / 卡 A-2）：字典 pickup_time_slot 的 value（如 08-10），
     * 由下单/改单传入的 pickupStartTime/pickupEndTime 时间窗归一而来；空=未选时段。
     */
    private String pickupTimeSlot;

    /**
     * 核销照片 URL（MinIO，A-6 /《108》§4.3）；网点代取必传
     */
    private String confirmPhoto;

    /**
     * 代取核销的网点员工 id（sys_user.id，A-6 /《108》§4.3）
     */
    private Long confirmerStaffId;

    /**
     * 到件通知状态（A-6 /《108》§3.1）：0=已通知 1=7天提醒 2=14天提醒 3=退回触发 4=已核销
     */
    private Integer pickupNoticeStatus;

    /**
     * 网点异常（A-6 /《108》§3.3）：0=无 1=拒收 2=退回 3=改址 4=破损
     */
    private Integer outletException;

    /**
     * 代取人姓名（网点代取时，A-6 /《108》§3.2.1）
     */
    private String pickupConfirmerName;

    /**
     * 代取人手机号（网点代取时，A-6 /《108》§3.2.1）
     */
    private String pickupConfirmerPhone;

    /**
     * 核销方式（A-6 /《108》§3.2.1）：PICKUP_CODE / PICKUP_CODE_PHONE / PROXY
     */
    private String pickupVerifyMethod;

    /**
     * 付款状态，1未付 2已付
     */
    private Integer paymentStatus;

    /**
     * 订单金额
     */
    private BigDecimal amount;

    /**
     * 距离(km)
     */
    private BigDecimal distance;

    /**
     * 计价依据：AGREEMENT=客户价格协议价；RULE=默认计费规则引擎。
     * null=历史单据（快照上线前），未知不编造。
     */
    private String priceBasis;

    /**
     * 命中的客户价格协议ID（price_basis=AGREEMENT 时有值，用于账单追溯协议条款）
     */
    private Long hitAgreementId;

    /**
     * 命中的默认规则版本标识（price_basis=RULE 时有值，由 ReloadDroolsRulesService 生成）
     */
    private String ruleVersion;

    /**
     * 协议回落原因：AGREEMENT_NOT_MATCHED=有协议但未命中（过期/未生效/重量段不符）；
     * AGREEMENT_ERROR=协议匹配异常。null=未发生回落（无协议走规则属正常计价）。
     */
    private String fallbackReason;

    /**
     * 超区标记（FEAT-024）：1=发件或收件地址未落入任何机构作业范围；0/null=未超区或未判定。
     * 由下单 BFF 判定后随订单落库，并触发 OUT_AREA 附加费自动写入。
     */
    private Integer outArea;

    /**
     * 预计到达时间
     */
    private LocalDateTime estimatedArrivalTime;

    /**
     * 备注（dev mock 生成器清理键：AUTO-MOCK 前缀，见 com.itxinfei.logistics.mock；
     * 业务侧禁用该前缀，否则会被 mock 清理误删）
     */
    private String remark;

    /**
     * 取消原因（status=12 已取消时填写）
     */
    private String cancelReason;

    /**
     * 取消时间
     */
    private LocalDateTime cancelTime;

    /**
     * 是否已开箱验视（P0-4 / PI-05）：0=未验视（含全部历史订单），1=已验视。
     * 揽收入口 {@code CourierController#detail} 硬闸门：非 1 一律拒绝，禁止纯前端勾选。
     */
    private Integer inspected;

    /**
     * 验视人（sys_user.id），验视落库时写入，作为留痕责任主体
     */
    private Long inspectBy;

    /**
     * 验视时间
     */
    private LocalDateTime inspectTime;

    /**
     * 验视结论（P0-4）：1=通过，2=拒收，3=需开箱复核；字典 sys_dict_type.code='inspect_result'。
     * 结论为 2（拒收）时禁止继续揽收，须走拒收流转。
     */
    private Integer inspectResult;

    /**
     * 验视内件品名（开箱所见实际内件，与下单申报品名可不同；落库留痕，面单可展示）
     */
    private String innerGoods;

    /**
     * 验视实重（kg，实测值；与计费重可不同，重量如实）
     */
    private BigDecimal actualWeight;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /**
     * 逻辑删除：0 未删 1 已删
     */
    @TableLogic
    private Integer deleted;

    /** 下单时间范围起点（仅分页查询条件，非表字段） */
    @TableField(exist = false)
    private LocalDateTime startTime;

    /** 下单时间范围终点（仅分页查询条件，非表字段） */
    @TableField(exist = false)
    private LocalDateTime endTime;

    /** 订单状态筛选集合（仅分页查询条件，in 过滤；非表字段） */
    @TableField(exist = false)
    private List<Integer> statusList;
}
