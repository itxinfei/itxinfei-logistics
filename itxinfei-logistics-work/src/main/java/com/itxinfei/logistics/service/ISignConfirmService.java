package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.SignConfirmRequestDTO;
import com.itxinfei.logistics.common.utils.Result;

/**
 * 签收跨服务补偿（C2）
 *
 * <p>三段写：运单(work) → 订单(oms) → 派件任务(work)。
 * 本地事务内完成「消息落库 + 运单 + 派件任务」，提交后中继订单；失败由
 * {@link #retryPending()} 幂等重放，直到三方一致或重试耗尽。</p>
 */
public interface ISignConfirmService {

    /**
     * 签收确认（幂等）：同一 {@code signNo} 重复调用不会重复写入已完成的消息。
     *
     * @param request 签收请求（含结算方式快照）
     * @return 处理结果；订单中继失败时返回业务错误，但本地写入已提交并登记补偿
     */
    Result confirm(SignConfirmRequestDTO request);

    /**
     * 重试待中继消息（定时任务入口）。
     *
     * @return 本轮成功转为已完成的条数
     */
    int retryPending();
}
