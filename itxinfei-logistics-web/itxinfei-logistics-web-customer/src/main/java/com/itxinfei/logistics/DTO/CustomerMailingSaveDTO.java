package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "寄件保存入参")
public class CustomerMailingSaveDTO {
    @Schema(description = "发件方地址簿id")
    private String sendAddress;
    @Schema(description = "收件方地址簿id")
    private String receiptAddress;
    @Schema(description = "取件时间")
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
}
