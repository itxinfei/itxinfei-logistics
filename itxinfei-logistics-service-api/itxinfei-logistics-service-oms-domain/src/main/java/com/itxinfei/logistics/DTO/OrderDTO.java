package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 订单 DTO（下单域，T-SEC-08/B4：必填/长度经 JSR-303 校验——仅 @Valid 生效处触发，
 * 分页查询等无 @Valid 场景不受影响；禁在本 DTO 加注解后直接用于部分更新端点的 @Valid）
 */
@Data
public class OrderDTO implements Serializable {
    private static final long serialVersionUID = 3355577312030835991L;
    /**
     * id
     *
     * <p>⚠️ 过渡契约：String 主键（itxinfei-logistics-oms 尚未切库）。String → Long 的统一收敛
     * 跟随《53-全量重构总体规划》执行，禁止单独改动类型。</p>
     */
    private String id;

    /**
     * 外部单号（批量导入幂等键，FEAT-002）
     *
     * <p>同租户下唯一（uk_tenant_external_no）。导入下单时传入即保证「同一外部单号只建一单」；
     * 为空表示线下/页面手工录单，不参与幂等约束（NULL 不受唯一索引约束）。</p>
     */
    @Size(max = 64, message = "外部单号超长")
    private String externalNo;

    /**
     * 快递承运商编码（111 §SPEC-2.3：决定电子面单走哪个渠道，如 SF / YTO；空=默认渠道）
     */
    @Size(max = 32, message = "承运商编码超长")
    private String carrierCode;

    /**
     * 内部订单号
     *
     * <p>现网以雪花/可读主键 id 作为对外展示的单号，order_no 另存业务单号；
     * XXL-Job 演示数据以 DEMO 前缀写入此处，供前台打「演示」标记与批量清理使用。</p>
     */
    @Size(max = 32, message = "订单号超长")
    private String orderNo;

    /**
     * 订单类型，1为同城订单，2为城际订单
     */
    @NotNull(message = "订单类型不能为空")
    private Integer orderType;


    /**
     * 取件类型，1为网点自寄，2为上门取件
     */
    @NotNull(message = "取件类型不能为空")
    private Integer pickupType;

    /**
     * 下单时间
     */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime createTime;

    /**
     * 客户id
     */
    private String memberId;

    /**
     * 收件人省份id
     */
    private String receiverProvinceId;

    /**
     * 收件人城市id
     */
    private String receiverCityId;

    /**
     * 收件人区县id
     */
    private String receiverCountyId;

    /**
     * 收件人乡镇id（dict_area.id，level=3；可空）
     */
    private String receiverTownId;

    /**
     * 收件人村id（dict_area.id，level=4；可空）
     */
    private String receiverVillageId;

    /**
     * 收件人详细地址
     */
    @NotBlank(message = "收件人详细地址不能为空")
    @Size(max = 200, message = "收件人详细地址超长")
    private String receiverAddress;
    /**
     * 收件人地址id
     */
    private String receiverAddressId;

    /**
     * 收件人姓名
     */
    @NotBlank(message = "收件人姓名不能为空")
    @Size(max = 50, message = "收件人姓名超长")
    private String receiverName;

    /**
     * 收件人电话
     */
    @NotBlank(message = "收件人电话不能为空")
    @Size(max = 20, message = "收件人电话超长")
    private String receiverPhone;

    /**
     * 发件人省份id
     */
    private String senderProvinceId;

    /**
     * 发件人城市id
     */
    private String senderCityId;

    /**
     * 发件人区县id
     */
    private String senderCountyId;

    /**
     * 发件人乡镇id（dict_area.id，level=3；可空）
     */
    private String senderTownId;

    /**
     * 发件人村id（dict_area.id，level=4；可空）
     */
    private String senderVillageId;

    /**
     * 发件人详细地址
     */
    @NotBlank(message = "发件人详细地址不能为空")
    @Size(max = 200, message = "发件人详细地址超长")
    private String senderAddress;

    /**
     * 发件人地址id
     */
    private String senderAddressId;

    /**
     * 发件人姓名
     */
    @NotBlank(message = "发件人姓名不能为空")
    @Size(max = 50, message = "发件人姓名超长")
    private String senderName;

    /**
     * 发件人电话
     */
    @NotBlank(message = "发件人电话不能为空")
    @Size(max = 20, message = "发件人电话超长")
    private String senderPhone;

    /**
     * 当前所在网点
     */
    private String currentAgencyId;

    /**
     * 付款方式,1.预结2到付
     */
    private Integer paymentMethod;

    /**
     * 投递方式,1.送上门 2.自提点自取（《07》§2.5 OrderDeliveryMode；可空，NULL 视为 1）
     */
    private Integer deliveryMode;

    /**
     * 自提点组织ID（sys_org.id，org_type=5 PICKUP_POINT）；仅 delivery_mode=2 使用，可空
     */
    private String pickupOrgId;

    /**
     * 入自提点时间（VLG-03）；非空即「待自取」派生档依据
     */
    private LocalDateTime pickupArriveTime;

    /**
     * 入自提点操作员ID（sys_user.id，VLG-03）
     */
    private String pickupOperatorId;

    /**
     * 自取核销时间（VLG-03）；非空即已自取签收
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
     * 取件时段开始时间（C24 / 卡 A-2）：HH:mm，与 pickupEndTime 成对出现；
     * 由服务端按字典 pickup_time_slot 归一为 pickupTimeSlot。
     */
    private String pickupStartTime;

    /**
     * 取件时段结束时间（C24 / 卡 A-2）：HH:mm，须晚于 pickupStartTime（同一天内）。
     */
    private String pickupEndTime;

    /**
     * 取件时段 code（C24 / 卡 A-2）：归一结果回显（字典 value，如 08-10），空=未选时段。
     */
    private String pickupTimeSlot;

    /**
     * 到件通知状态 0=已通知 1=7天提醒 2=14天提醒 3=退回触发 4=已核销（A-6 /《108》§4.3）
     */
    private Integer pickupNoticeStatus;

    /**
     * 网点异常 0=无 1=拒收 2=退回 3=改址 4=破损（A-6 /《108》§4.3）
     */
    private Integer outletException;

    /**
     * 核销照片 URL（MinIO；网点代取必填，A-6）
     */
    private String confirmPhoto;

    /**
     * 代取核销的网点员工 id（sys_user.id，String 遗留口径，A-6）
     */
    private String confirmerStaffId;

    /**
     * 核销方式 PICKUP_CODE/PICKUP_CODE_PHONE/PROXY（A-6 /《108》§3.2.1）
     */
    private String pickupVerifyMethod;

    /**
     * 代取人姓名（A-6）
     */
    private String pickupConfirmerName;

    /**
     * 代取人手机号（A-6）
     */
    private String pickupConfirmerPhone;

    /**
     * 付款状态,1.未付2已付
     */
    private Integer paymentStatus;

    /**
     * 金额
     */
    private BigDecimal amount;

    /**
     * 预计到达时间
     */
    private LocalDateTime estimatedArrivalTime;

    /**
     * 距离
     */
    private BigDecimal distance;

    /**
     * 计价依据：AGREEMENT=客户价格协议价；RULE=默认计费规则引擎（见 Order.PRICE_BASIS_*）
     */
    private String priceBasis;

    /**
     * 命中的客户价格协议ID（price_basis=AGREEMENT 时有值）
     */
    private Long hitAgreementId;

    /**
     * 命中的默认规则版本标识（price_basis=RULE 时有值）
     */
    private String ruleVersion;

    /**
     * 协议回落原因（见 Order.FALLBACK_*）；null=未发生回落
     */
    private String fallbackReason;

    /**
     * 运费明细（ORD-03）：算价时按计价分支组装，仅用于试算/展示，不落库。
     * RULE 分支含 totalWeight/firstWeight/firstFee/continuedWeight/continuedFee/continuedFeeAmount/amount/ruleVersion；
     * AGREEMENT 分支含 amount/agreementId；RATE_CARD 分支含 amount/cardNo/fees。
     */
    private Map<String, Object> priceDetail;

    /**
     * 超区标记（FEAT-024）：1=发件或收件地址未落入任何机构作业范围；0/null=未超区或未判定。
     * 由下单 BFF 判定后随订单落库，并触发 OUT_AREA 附加费自动写入。
     */
    private Integer outArea;

    /**
     * 订单状态（紧凑码 1~12，见 OrderStatus）：
     * 1待取件 2已取件 3网点自寄 4网点入库 5待装车 6运输中 7网点出库 8待派送 9派送中 10已签收 11拒收 12已取消
     */
    private Integer status;

    /**
     * 取消原因（status=12 时必填）
     */
    private String cancelReason;

    /**
     * 取消时间
     */
    private LocalDateTime cancelTime;

    /**
     * 是否已开箱验视（P0-4 / PI-05）：0=未验视（含全部历史订单），1=已验视。
     * DTO 与实体同名同类型，MapStruct 直接映射。
     */
    private Integer inspected;

    /**
     * 验视人（sys_user.id）。DTO 侧为 String（跨服务 ID 一律字符串传输），
     * MapStruct 内置 Number↔String 自动转实体 Long。
     */
    private String inspectBy;

    /**
     * 验视时间
     */
    private LocalDateTime inspectTime;

    /**
     * 验视结论（P0-4）：1=通过，2=拒收，3=需开箱复核；字典 inspect_result
     */
    private Integer inspectResult;

    /**
     * 验视内件品名（开箱所见实际内件）
     */
    private String innerGoods;

    /**
     * 验视实重（kg，实测值）
     */
    private BigDecimal actualWeight;

    /**
     * 下单时间范围起点（分页查询用：create_time >= startTime，yyyy-MM-dd HH:mm:ss）
     */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime startTime;

    /**
     * 下单时间范围终点（分页查询用：create_time <= endTime，yyyy-MM-dd HH:mm:ss）
     */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime endTime;

    /**
     * 页码
     */
    private Integer page;

    /**
     * 页尺寸
     */
    private Integer pageSize;

    /**
     * 订单状态筛选列表（in 查询；空=不筛。与 pageLikeForCustomer 同口径）
     */
    private List<Integer> statusList;

    @Valid
    @NotNull(message = "货物信息不能为空")
    private OrderCargoDto orderCargoDto;
}
