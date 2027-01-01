/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账账单导入入参
 */
package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 快递对账账单导入入参（EMS-04）：管理端把渠道账单粘贴/解析成行后提交，
 * 服务端只做校验、匹配与落库，不再解析 Excel/CSV 文件格式。
 */
@Data
public class EmsReconcileImportDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 快递渠道编码（CourierProviderConfig.code） */
    private String providerCode;

    /** 快递渠道名称（渠道档案未维护时用账单上的名称） */
    private String providerName;

    /** 对账网点ID（可空：中心统一对账） */
    private Long stationId;

    /** 账期 yyyy-MM */
    private String billMonth;

    /** 备注 */
    private String remark;

    /** 账单行：运单号 + 重量 + 金额 */
    private List<Line> items;

    /** 账单明细行 */
    @Data
    public static class Line implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 运单号（必填） */
        private String waybillNo;

        /** 渠道计费重量(kg)，可空 */
        private BigDecimal weight;

        /** 渠道账单金额，可空（空按 0 计） */
        private BigDecimal amount;
    }
}
