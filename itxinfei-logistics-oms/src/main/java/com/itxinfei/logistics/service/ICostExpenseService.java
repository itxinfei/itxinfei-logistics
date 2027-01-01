package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.CostExpense;

import java.util.List;
import java.util.Map;

/**
 * 加油/ETC 成本票据采集、审核与归集服务（C23，《133》AC-6）。
 *
 * <p>审核通过后经 work 模块 CostFeign 回写 work_task_cost；无趟次先待归集，
 * 补关联趟次后再回写；驳回只留审核备注，不计趟成本。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
public interface ICostExpenseService {

    /** 手工登记单条票据（bill_no 同租户幂等，重复返回既有记录） */
    CostExpense submit(Map<String, Object> body, Long operatorId);

    /**
     * Excel 解析后的行批量导入（JSON 行）。
     * 返回 total/successCount/duplicateCount/failCount 与重复单号、失败行明细。
     */
    Map<String, Object> importRows(List<Map<String, Object>> rows, Long operatorId);

    /** 分页查询：审核态/类型/归集态/车牌/关键字（单号、车牌、司机）/费用时间区间 */
    Page<CostExpense> page(Integer page, Integer pageSize, String status, String costType,
                           String collectStatus, String plateNo, String keyword,
                           String beginTime, String endTime);

    /** 审核通过：PENDING→APPROVED；有趟次同事务回写 work_task_cost，无趟次置待归集 */
    CostExpense approve(Long id, Long operatorId, String remark);

    /** 审核驳回：PENDING→REJECTED，驳回原因必填，不产生趟成本 */
    int reject(Long id, Long operatorId, String remark);

    /** 待归集票据补关联趟次并回写 work_task_cost（仅 APPROVED + 待归集可操作） */
    CostExpense linkTask(Long id, Long taskTransportId, Long truckId, Long driverId, Long operatorId);
}
