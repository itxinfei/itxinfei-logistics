package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintQueryDTO;
import com.itxinfei.logistics.entity.OmsComplaintOrder;

import java.util.List;
import java.util.Map;

/**
 * 客服工单服务（C19，发起 → 受理 → 处理/定责 → 关闭，破损可转 EXC-01 理赔）。
 *
 * <p>状态流转唯一真源 {@code StateTransitionValidator#validateComplaintTransition}；
 * 本服务禁止自行判断"能否流转"。</p>
 */
public interface IComplaintService extends IService<OmsComplaintOrder> {

    /** 发起工单（状态置 PENDING，写 deadline = 受理时限 + 阈值天数） */
    OmsComplaintOrder create(ComplaintCreateDTO dto, Long operatorId);

    /** 分页查询（订单/状态/类型/来源/责任方/仅超期 过滤） */
    IPage<OmsComplaintOrder> page(ComplaintQueryDTO query, Integer page, Integer pageSize);

    /** 详情 */
    OmsComplaintOrder detail(Long id);

    /** 受理（PENDING → PROCESSING，认领 handlerId） */
    OmsComplaintOrder accept(Long id, Long handlerId);

    /** 处理（PROCESSING → RESOLVED，填结论 + 定责；责任方 DRIVER 时 driverId 必填） */
    OmsComplaintOrder process(Long id, ComplaintProcessDTO dto, Long operatorId);

    /** 关闭（RESOLVED → CLOSED，写 closeTime；KPI 归因口径以此为准） */
    OmsComplaintOrder close(Long id, Long operatorId);

    /** 取消（仅 PENDING → CANCELLED） */
    boolean cancel(Long id, Long operatorId);

    /** 破损工单转理赔（复用 EXC-01 登记，回填 claimId；仅 DAMAGE 类型且有关联订单） */
    OmsComplaintOrder toClaim(Long id, Long operatorId);

    /**
     * 按关闭时间归月，取「已关闭且定责到司机」的工单数（work KPI complaintCount 回写用）。
     *
     * @param month 统计月份 yyyy-MM
     * @return 每行 {driverId, cnt}
     */
    List<Map<String, Object>> countClosedByDriverInMonth(String month);
}
