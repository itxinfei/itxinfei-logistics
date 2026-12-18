/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入错误项 DTO
 */
package com.itxinfei.logistics.DTO;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 批量导入的单条字段级错误（FEAT-002）。
 *
 * <p>验收口径：失败行必须能说清「哪一行的哪个字段因为什么失败」，
 * 因此 field 用模板列名（中文），reason 为可直接展示给操作者的中文说明。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderImportErrorItemDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 出错字段（模板列名，如「寄件人电话」）
     */
    private String field;

    /**
     * 失败原因（中文）
     */
    private String reason;
}
