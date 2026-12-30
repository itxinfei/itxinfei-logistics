package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalTime;

@Data
@Schema(description = "寄件保存入参")
public class CustomerMailingSaveDTO {
    @Schema(description = "发件方地址簿id")
    private String sendAddress;
    @Schema(description = "收件方地址簿id")
    private String receiptAddress;
    /**
     * 取件时段开始时间（C24，同一天内 HH:mm，须早于 pickupEndTime）
     */
    @Schema(description = "取件时段开始时间 HH:mm")
    private LocalTime pickupStartTime;
    /**
     * 取件时段结束时间（C24，同一天内 HH:mm，须晚于 pickupStartTime）
     */
    @Schema(description = "取件时段结束时间 HH:mm")
    private LocalTime pickupEndTime;
    /**
     * 旧版字符串取件时间（过渡兼容，如 "HH:mm-HH:mm" 或 "yyyy-MM-dd HH:mm"）；新客户端请传两个 LocalTime
     */
    @Deprecated
    @Schema(description = "旧版取件时间字符串（过渡兼容）")
    private String pickUpTime;
    @Schema(description = "取件方式")
    private Integer pickupType;
    @Schema(description = "付款方式,1.预结2到付")
    private Integer payMethod;
    @Schema(description = "投递方式,1.送上门2.自提点自取;不传默认送上门")
    private Integer deliveryMode;
    @Schema(description = "自提点组织ID,自提点自取时必填")
    private String pickupOrgId;
    @Schema(description = "物品类型")
    private String goodsType;
    @Schema(description = "物品名称")
    private String goodsName;
    @Schema(description = "物品重量")
    private String goodsWeight;
    /**
     * 承运商编码（111 §SPEC-2.3，可选）：SF/YTO/ZTO/STO/YD/JTSD/JD/DBL，
     * 留空则面单侧按 {@code xinfei.courier.default-code} 走默认渠道。
     */
    @Schema(description = "承运商编码（可选，留空走默认渠道）")
    private String carrierCode;
}
