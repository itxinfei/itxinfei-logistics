/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入结果 DTO
 */
package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入单行处理结果（FEAT-002）。
 *
 * <p>预检与提交返回同一结构：预检时 orderId/orderNo 为空、amount 为试算金额；
 * 提交时为实际落库结果。</p>
 */
@Data
public class OrderImportResultDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Excel 数据行号（不含表头，从 1 起）
     */
    private Integer rowNo;

    /**
     * 是否可入库：true=校验通过且计费成功（预检口径）/已成功或幂等命中（提交口径）
     */
    private boolean success;

    /**
     * 幂等命中：该外部单号在库中已存在，未重复建单（不计失败）
     */
    private boolean duplicated;

    /**
     * 订单id（提交成功时有值）
     */
    private String orderId;

    /**
     * 订单号（提交成功时有值）
     */
    private String orderNo;

    /**
     * 金额（预检=试算金额；提交=订单金额）
     */
    private BigDecimal amount;

    /**
     * 字段级错误（空=无错误）
     */
    private List<OrderImportErrorItemDTO> errors = new ArrayList<>();
}
