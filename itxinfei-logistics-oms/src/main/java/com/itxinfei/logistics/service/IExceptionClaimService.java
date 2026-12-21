package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimQueryDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.entity.OmsExceptionClaim;

import java.util.List;
import java.util.Map;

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
     * 导出留痕行（与 page 同筛选条件，不分页；单次上限 5000 行）
     *
     * <p>供管理端「全流程留痕可导出」DoD；返回中文表头 Map 行，前端组 CSV。</p>
     */
    List<Map<String, Object>> exportRows(ExceptionClaimQueryDTO query);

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

    /**
     * 退回自提点（K1，《107》§SPEC-3.3）。
     *
     * <p>仅限自提点自取订单且当前为拒收(11)：订单 11→9 派送中（重新安排派送/客户自取），
     * 同时登记库存 +1 待发箱（与本方法同事务）；claim 状态不变，仅写退回留痕。
     * 已触发过的签收后结算不回退（用户拍板口径）。</p>
     *
     * @throws IllegalArgumentException 记录不存在/已退回/状态不符/非自提点单/非拒收态
     */
    OmsExceptionClaim returnToOutlet(Long id, Long operatorId);

    /**
     * 按登记月份取已定责的理赔明细（《79》卡 F 绩效归因用）。
     *
     * <p>只返回 status ∈ {已定责, 已赔付} 且 responsible_party 非空的记录 ——
     * 未定责的理赔没有责任方，计入绩效会把无辜的司机/承运商算成异常，
     * 已取消的（status=4）更不该计入。</p>
     *
     * @param month      统计月份 yyyy-MM
     * @param partyNames 责任方枚举名（如 DRIVER、CARRIER），为空则不限
     * @return 理赔明细（按登记时间升序）
     */
    List<OmsExceptionClaim> monthDetail(String month, List<String> partyNames);
}
