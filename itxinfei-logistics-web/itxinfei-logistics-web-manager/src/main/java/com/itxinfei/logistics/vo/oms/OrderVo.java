package com.itxinfei.logistics.vo.oms;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.itxinfei.logistics.vo.base.AreaSimpleVo;
import com.itxinfei.logistics.vo.work.TaskPickupDispatchVo;
import com.itxinfei.logistics.vo.work.TransportOrderVo;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Schema(description = "订单信息")
public class OrderVo implements Serializable {
    private static final long serialVersionUID = 1713530076914843839L;
    @Schema(description = "id")
    private String id;

    @Schema(description = "内部订单号（演示数据为 DEMO 前缀，用于前台打标与批量清理）")
    private String orderNo;

    @Schema(description = "订单类型，1为同城订单，2为城际订单")
    private Integer orderType;

    @Schema(description = "取件类型，1为网点自寄，2为上门取件")
    private Integer pickupType;

    @Schema(description = "下单时间")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime createTime;

    // 说明：memberId 为客户ID（与订单服务 OrderDTO.memberId 对应），如需完整客户模型可扩展 CustomerVo 关联
    @Schema(description = "客户id")
    private String memberId;

    @Schema(description = "收件人省份")
    private AreaSimpleVo receiverProvince;

    @Schema(description = "收件人城市")
    private AreaSimpleVo receiverCity;

    @Schema(description = "收件人区县")
    private AreaSimpleVo receiverCounty;

    @Schema(description = "收件人乡镇")
    private AreaSimpleVo receiverTown;

    @Schema(description = "收件人村")
    private AreaSimpleVo receiverVillage;

    @Schema(description = "收件人详细地址")
    private String receiverAddress;

    @Schema(description = "收件人姓名")
    private String receiverName;

    @Schema(description = "收件人电话")
    private String receiverPhone;

    @Schema(description = "发件人省份")
    private AreaSimpleVo senderProvince;

    @Schema(description = "发件人城市")
    private AreaSimpleVo senderCity;

    @Schema(description = "发件人区县")
    private AreaSimpleVo senderCounty;

    @Schema(description = "发件人乡镇")
    private AreaSimpleVo senderTown;

    @Schema(description = "发件人村")
    private AreaSimpleVo senderVillage;

    @Schema(description = "发件人详细地址")
    private String senderAddress;

    @Schema(description = "发件人姓名")
    private String senderName;

    @Schema(description = "发件人电话")
    private String senderPhone;

    @Schema(description = "付款方式,1.预结2到付")
    private Integer paymentMethod;

    @Schema(description = "投递方式,1.送上门2.自提点自取;不传默认送上门")
    private Integer deliveryMode;

    @Schema(description = "自提点组织ID,自提点自取时必填")
    private String pickupOrgId;

    @Schema(description = "付款状态,1.未付2已付")
    private Integer paymentStatus;

    @Schema(description = "金额")
    private BigDecimal amount;

    @Schema(description = "预计到达时间")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime estimatedArrivalTime;

    @Schema(description = "距离，单位：公里")
    private BigDecimal distance;

    @Schema(description = "订单状态（紧凑码 1~12）：1待取件 2已取件 3网点自寄 4网点入库 5待装车 6运输中 7网点出库 8待派送 9派送中 10已签收 11拒收 12已取消")
    private Integer status;

    @Schema(description = "取消原因（status=12 时有值）")
    private String cancelReason;

    @Schema(description = "取消时间")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime cancelTime;

    // 收寄验视留痕（PI-05，《118》P0）：揽收时快递员开箱验视后由 courier 端写入，管理端详情只读回显
    @Schema(description = "是否已开箱验视：0=未验视（含历史订单），1=已验视")
    private Integer inspected;

    @Schema(description = "验视人（sys_user.id）")
    private String inspectBy;

    // 验视人姓名仅用于详情回显（管理端按 inspectBy 查 sys_user 填充），不落 oms_order
    @Schema(description = "验视人姓名（回显用）")
    private String inspectByName;

    @Schema(description = "验视时间")
    @JsonFormat(
            pattern = "yyyy-MM-dd HH:mm:ss"
    )
    private LocalDateTime inspectTime;

    @Schema(description = "验视结论：1=通过，2=拒收，3=需开箱复核；字典 inspect_result")
    private Integer inspectResult;

    @Schema(description = "验视内件品名（开箱所见实际内件）")
    private String innerGoods;

    @Schema(description = "验视实重（kg，实测值）")
    private BigDecimal actualWeight;

    @Schema(description = "页码")
    private Integer page;

    @Schema(description = "页尺寸")
    private Integer pageSize;

    @Schema(description = "取件信息")
    private TaskPickupDispatchVo taskPickup;

    @Schema(description = "派件信息")
    private TaskPickupDispatchVo taskDispatch;

    @Schema(description = "运单信息")
    private TransportOrderVo transportOrder;
}
