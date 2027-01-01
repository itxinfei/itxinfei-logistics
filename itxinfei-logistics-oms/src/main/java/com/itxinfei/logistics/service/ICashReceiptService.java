package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CashReceipt;

import java.math.BigDecimal;

/**
 * 线下现金收款登记服务（C18）。
 *
 * <p>司机上报（幂等）+ 财务核对（确认 / 争议）状态机。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
public interface ICashReceiptService extends IService<CashReceipt> {

    /**
     * 司机上报现金收款。
     *
     * <p>必传凭证照片；同一 order_id 重复上报幂等返回既有记录，不新建。
     * driverId 由 BFF 从登录态解析后传入，服务层不信任请求体中的 driverId。</p>
     *
     * @return 落库或既有记录
     */
    CashReceipt submit(Long orderId, Long driverId, BigDecimal amount, String photoUrl, String remark);

    /**
     * 管理端分页：可按状态 / 订单 / 司机筛选，默认按创建时间倒序。
     */
    Page<CashReceipt> page(Integer page, Integer pageSize, Integer status, Long orderId, Long driverId);

    /**
     * 财务确认收款：仅待核对可操作，确认后状态不可再改。
     *
     * @return 影响行数
     */
    int confirm(Long id, Long operatorId, String remark);

    /**
     * 财务标记争议：仅待核对可操作，争议原因必填。
     *
     * @return 影响行数
     */
    int dispute(Long id, Long operatorId, String remark);
}
