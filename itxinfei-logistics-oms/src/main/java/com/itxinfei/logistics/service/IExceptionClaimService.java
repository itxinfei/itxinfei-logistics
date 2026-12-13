package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimQueryDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.entity.OmsExceptionClaim;

/**
 * 异常理赔服务（EXC-01 三段式：登记 → 定责 → 赔付）。
 *
 * <p>状态流转唯一真源 {@code StateTransitionValidator#validateExceptionClaimTransition}；
 * 本服务禁止自行判断"能否流转"。</p>
 */
public interface IExceptionClaimService extends IService<OmsExceptionClaim> {

    /**
     * 登记理赔（状态置 REGISTERED，写入 deadline = 登记时间 + 阈值天数）
     *
     * @param operatorId 操作人ID（可空，系统态触发时为 null）
     */
    OmsExceptionClaim register(ExceptionClaimRegisterDTO dto, Long operatorId);

    /**
     * 分页查询（支持订单/状态/责任方/异常类型/仅超期过滤）
     */
    IPage<OmsExceptionClaim> page(ExceptionClaimQueryDTO query, Integer page, Integer pageSize);

    /**
     * 定责（REGISTERED → RESPONSIBILITY_CONFIRMED）
     */
    OmsExceptionClaim confirmResponsibility(Long id, ExceptionClaimConfirmDTO dto, Long operatorId);

    /**
     * 赔付（RESPONSIBILITY_CONFIRMED → COMPENSATED；不入支付通道）
     */
    OmsExceptionClaim compensate(Long id, ExceptionClaimCompensateDTO dto, Long operatorId);

    /**
     * 取消（仅 REGISTERED → CANCELLED）
     */
    boolean cancel(Long id, Long operatorId);
}
