package com.itxinfei.logistics.service.loadplan;

import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;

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
 * @author itxinfei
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
}
