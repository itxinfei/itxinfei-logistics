/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入提交结果 DTO
 */
package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入提交结果（FEAT-002）：批次汇总 + 逐行结果。
 *
 * <p>逐行结果直接回给前端展示（行号 + 字段 + 原因），避免为看结果再拉一次接口；
 * 服务端同时落库留痕，便于事后审计与重导。</p>
 */
@Data
public class OrderImportSubmitResultDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 批次汇总
     */
    private OrderImportJobDTO job;

    /**
     * 逐行结果
     */
    private List<OrderImportResultDTO> rows = new ArrayList<>();
}
