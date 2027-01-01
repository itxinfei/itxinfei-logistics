package com.itxinfei.logistics.service.station;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.HandoverConfirmDTO;
import com.itxinfei.logistics.DTO.ReceiptQueryDTO;
import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.DTO.StationCheckinDTO;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.station.HandoverOrder;
import com.itxinfei.logistics.entity.station.StationCheckin;
import com.itxinfei.logistics.entity.station.WorkReceipt;

import java.util.List;

/**
 * 场站作业服务（FEAT-027/028）：到场签到、交接双方确认、回单四态。
 *
 * <p>轻表口径（用户拍板 opt_light_tables）：复用既有 work_load_plan / work_task_transport 主数据，
 * 不新建场站/月台重表。发车门禁读 {@link #isHandoverConfirmed(Long)}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
public interface IStationOpsService {

    /**
     * 到场签到（幂等：同方案已有签到直接返回既有记录）
     *
     * @param dto planId 必填；task/truck 为空时按方案带出
     */
    StationCheckin checkin(StationCheckinDTO dto);

    /** 按方案查签到记录（无则 null） */
    StationCheckin findCheckinByPlan(Long planId);

    /**
     * 创建交接单（幂等：同方案已有未取消的交接单直接返回）
     *
     * @param planId 配载方案ID
     */
    HandoverOrder createHandover(Long planId);

    /**
     * 交接确认：交方/接方各自调用一次，双方确认后 status=2。
     * 破损数量与说明由任一方在确认时登记。
     */
    HandoverOrder confirm(HandoverConfirmDTO dto);

    /** 按方案查交接单（无则 null） */
    HandoverOrder findHandoverByPlan(Long planId);

    /** 交接是否双方确认（发车门禁用；无交接单=未确认） */
    boolean isHandoverConfirmed(Long planId);

    /**
     * 上传回单（幂等：同任务+运单+来源已有已传记录时更新 URL 与时间，不重复建行）
     */
    WorkReceipt upload(ReceiptUploadDTO dto);

    /** 归档 */
    void archive(Long id, Long operatorId);

    /** 核销 */
    void verify(Long id, Long operatorId);

    /** 回单分页 */
    Page<WorkReceipt> page(ReceiptQueryDTO query);

    /** 按运输任务查回单 */
    List<WorkReceipt> listByTask(Long taskTransportId);

    /** 该运输任务是否有有效回单（state>=已传） */
    boolean hasValidReceipt(Long taskTransportId);

    /**
     * 回单缺失清单：指定时间范围内已实际交付、但无有效回单的运输任务。
     *
     * @param from 交付时间起（可空=不限）
     * @param to   交付时间止（可空=不限）
     */
    List<TaskTransport> missingReceiptTasks(java.time.LocalDateTime from, java.time.LocalDateTime to);
}
