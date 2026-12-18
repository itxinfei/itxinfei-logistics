/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入行 DTO
 */
package com.itxinfei.logistics.DTO;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * 批量导入的一行（FEAT-002）：一行 = 一票货 = 一张订单。
 *
 * <p>rowNo 为 Excel 数据行号（不含表头，从 1 起），仅用于把失败原因定位回原文件的某一行；
 * 服务端不依赖它做业务。order 字段命名与 {@link OrderDTO} 完全一致，由 BFF 从模板列映射得到。</p>
 *
 * <p>注意：本 DTO 不用 {@code @Valid} 触发全局校验——导入需要「逐行、逐字段」给出可展示的
 * 结构化错误（行号 + 字段名 + 中文原因），因此校验由 oms 的 OrderImportValidator 手工执行。</p>
 */
@Data
public class OrderImportRowDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Excel 数据行号（不含表头，从 1 起）
     */
    @NotNull(message = "行号不能为空")
    private Integer rowNo;

    /**
     * 该行对应的订单数据
     */
    @Valid
    @NotNull(message = "订单数据不能为空")
    private OrderDTO order;

    /**
     * BFF 预置的本行错误（FEAT-002 hybrid 地址来源需要）。
     *
     * <p>BFF 在聚合阶段就会做「会员存在性」「地址簿归属」校验，这些错误发生在 oms 之前；
     * 为了让失败行仍然计入批次统计（totalRows/failRows）并回传统一结构，
     * 由 BFF 把原因写在这里，oms 校验时优先返回。</p>
     */
    private String presetError;
}
