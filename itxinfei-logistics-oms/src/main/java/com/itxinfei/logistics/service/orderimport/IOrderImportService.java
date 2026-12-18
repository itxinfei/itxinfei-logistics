/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单批量导入服务接口
 */
package com.itxinfei.logistics.service.orderimport;

import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;

import java.util.List;

/**
 * 批量导入下单服务（FEAT-002）。
 *
 * <p>两段式：预检只校验+试算不落库；确认后提交才落批次并逐行建单。</p>
 */
public interface IOrderImportService {

    /**
     * 预检：逐行做字段校验 + 运费试算，不落任何库。
     *
     * @param request 导入请求（文件名 + 操作人 + 行数据）
     * @return 逐行结果（含行号、字段级错误、试算金额）
     */
    List<OrderImportResultDTO> preview(OrderImportRequestDTO request);

    /**
     * 提交：落批次记录，逐行独立事务建单（允许部分成功），失败行写错误表。
     *
     * @param request 导入请求
     * @return 批次汇总 + 逐行结果
     */
    OrderImportSubmitResultDTO submit(OrderImportRequestDTO request);
}
