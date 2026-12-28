package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintQueryDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.DTO.ComplaintStatsDTO;
import com.itxinfei.logistics.entity.OmsComplaintOrder;

import java.util.List;
import java.util.Map;

/**
 * 客服工单服务（C19，《86》§7.3 6 态重做：提交 → 受理 → 定责 → 赔付 → 关闭 / 驳回）。
 *
 * <p>状态流转唯一真源 {@code StateTransitionValidator#validateComplaintTransition}；
 * 本服务禁止自行判断"能否流转"。</p>
 */
public interface IComplaintService extends IService<OmsComplaintOrder> {

    /** 发起工单（状态置 SUBMITTED，写 deadline + SLA 截止时间） */
    OmsComplaintOrder create(ComplaintCreateDTO dto, Long operatorId);

    /** 分页查询（订单/状态/类型/来源/责任方/仅超期 过滤） */
    IPage<OmsComplaintOrder> page(ComplaintQueryDTO query, Integer page, Integer pageSize);

    /** 详情 */
    OmsComplaintOrder detail(Long id);

    /** 受理（SUBMITTED → ACCEPTED，认领 handlerId） */
    OmsComplaintOrder accept(Long id, Long handlerId);

    /** 定责（ACCEPTED → FAULT_CONFIRMED，填定责方向 + 定责明细） */
    OmsComplaintOrder fault(Long id, ComplaintProcessDTO dto, Long operatorId);

    /** 处理（兼容旧端点，委托 {@link #fault}） */
    OmsComplaintOrder process(Long id, ComplaintProcessDTO dto, Long operatorId);

    /** 赔付（FAULT_CONFIRMED → COMPENSATED，复用 EXC-01 赔付结论） */
    OmsComplaintOrder compensate(Long id, ComplaintCompensateDTO dto, Long operatorId);

    /** 关闭（FAULT_CONFIRMED / COMPENSATED → CLOSED，写 resolveTime；KPI 归因口径以此为准） */
    OmsComplaintOrder close(Long id, Long operatorId);

    /** 驳回（SUBMITTED / ACCEPTED → REJECTED，rejectReason 必填） */
    OmsComplaintOrder reject(Long id, ComplaintRejectDTO dto, Long operatorId);

    /** 取消（兼容旧端点，委托 {@link #reject}，默认原因「客户撤销」） */
    boolean cancel(Long id, Long operatorId);

    /** 破损工单转理赔（复用 EXC-01 登记，回填 exceptionClaimId；仅 DAMAGE 类型且有关联订单） */
    OmsComplaintOrder toClaim(Long id, Long operatorId);

    /** SLA 监控扫描未结工单（SUBMITTED/ACCEPTED/FAULT_CONFIRMED/COMPENSATED） */
    List<OmsComplaintOrder> listSlaOpen();

    /** SLA 分级监控：剩余50%升级一级、超时100%升级二级，幂等不重复升级 */
    Map<String, Object> runSlaMonitor();

    /** KPI 本地消息补偿：按月份触发 work 侧 rebuild 覆盖校正，幂等 */
    Map<String, Object> retryKpiOutbox();

    /**
     * 按解决时间归月，取「已关闭且定责到司机」的工单数（work KPI complaintCount 回写用）。
     *
     * @param month 统计月份 yyyy-MM
     * @return 每行 {driverId, cnt}
     */
    List<Map<String, Object>> countClosedByDriverInMonth(String month);

    /**
     * 统计报表（《86》§SPEC-5.1，Q-X64）：闭环率 / 处理时长 P50·P95 / 责任方分布 / 月度趋势 / 超期未处理。
     *
     * @param fromMonth 起始月 yyyy-MM（含），空=近 6 个月
     * @param toMonth   结束月 yyyy-MM（含），空=当月
     */
    ComplaintStatsDTO stats(String fromMonth, String toMonth);
}
