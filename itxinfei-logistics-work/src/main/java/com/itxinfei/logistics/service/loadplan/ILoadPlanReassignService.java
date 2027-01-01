package com.itxinfei.logistics.service.loadplan;

import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;
import com.itxinfei.logistics.DTO.ReassignTaskView;

import java.util.List;

/**
 * 配载改派服务（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>存在原因：跨服务通道只有通用 CRUD（{@code TransportTaskFeign} / {@code DriverJobFeign} /
 * {@code LoadPlanFeign}），没有改派语义方法；改派要同时写「任务车 + 方案车/司机 + 作业单」三处，
 * 若由 dispatch 多次 Feign 拼装，半途失败会留脏数据。故收敛为 work 侧单一入口、单事务完成。</p>
 *
 * <p>调用方是 dispatch 编排层（选备用车 → 调本接口 → 留痕）。本服务不做备用车选择，
 * 只校验入参与方案状态。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface ILoadPlanReassignService {

    /**
     * 执行改派。
     *
     * @param planId 配载方案ID
     * @param dto    目标车辆/司机与原因
     * @return 处理结果（outcome 见 {@link ReassignResultDTO} 常量），不抛异常表示业务性跳过
     * @throws com.itxinfei.logistics.common.exception.XfException 参数非法（方案不存在、目标车为空等）
     */
    ReassignResultDTO reassign(Long planId, LoadPlanReassignDTO dto);

    /**
     * 查某车辆/司机名下「仍可改派」的任务视图（供 dispatch 自动改派编排使用）。
     *
     * <p>只返回方案状态 DRAFT/CONFIRMED/LOADING、且运输任务 PENDING/PROCESSING/CONFIRM 的记录；
     * SEALED 起不进列表。truckId 与 driverId 至少传一个，两者都传时取并集（车辆维度为主）。</p>
     *
     * @param truckId  车辆ID（可空）
     * @param driverId 司机ID（可空）
     * @return 受影响任务视图，无则空列表
     */
    List<ReassignTaskView> listActiveReassignTasks(Long truckId, Long driverId);
}
