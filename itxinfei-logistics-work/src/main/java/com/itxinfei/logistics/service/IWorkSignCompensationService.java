package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.SignApplyDTO;

/**
 * 妥投本地消息补偿服务（C2 / SIG-006）。
 *
 * <p>把妥投的三方状态写（运单 / 订单 / 派件任务）从 BFF 下沉到本服务，失败靠
 * {@code work_sign_compensation} 表续跑，保证「任一步失败后，补偿窗口内三方状态一致」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-18
 */
public interface IWorkSignCompensationService {

    /**
     * 提交妥投编排（幂等）。
     *
     * <p>先落一行待处理，再同步尽力执行三方写；全部成功即返回；任一步失败则保留待处理
     * 交给定时补偿，并向调用方说明「已登记自动补偿」（不谎报成功）。
     * 同一 {@code requestNo} 重复提交命中同一行：已成功直接返回成功，未完成则再试一次。</p>
     *
     * @param dto 编排入参（requestNo/orderId/transportOrderId/taskId/signed 必填）
     */
    void apply(SignApplyDTO dto);

    /**
     * 补偿扫描：领取到期的待处理行并续跑未完成的步骤。
     *
     * @return 本轮处理成功的条数
     */
    int retryPending();
}
