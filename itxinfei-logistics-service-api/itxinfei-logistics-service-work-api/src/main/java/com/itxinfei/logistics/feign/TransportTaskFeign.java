package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.dashboard.TaskDashboardSummaryDTO;
import com.itxinfei.logistics.DTO.dashboard.TripsVolumeDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.TransportTaskFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

// 注意：不要在接口上加类级 @RequestMapping。否则 Feign 代理与 fallback @Component 都会被
// Spring MVC 注册相同路径，启动时报 Ambiguous mapping。路径前缀下沉到每个方法。
@FeignClient(value = "itxinfei-logistics-work", fallback = TransportTaskFeignFallback.class)
public interface TransportTaskFeign {
    /**
     * 新增运输任务
     *
     * @param dto 运输任务信息
     * @return 运输任务信息
     */
    @PostMapping("/transport-task")
    TaskTransportDTO save(@RequestBody TaskTransportDTO dto);

    /**
     * 修改运输任务信息
     *
     * @param id  运输任务id
     * @param dto 运输任务信息
     * @return 运输任务信息
     */
    @PutMapping("/transport-task/{id}")
    TaskTransportDTO updateById(@PathVariable(name = "id") Long id, @RequestBody TaskTransportDTO dto);

    /**
     * 到达确认（运输任务 2 进行中 → 3 待确认）
     *
     * <p>司机端交付要先把任务推进到"待确认"，再置 4 已交付；状态机不允许 2→4 直跳。
     * 幂等：已是 3/4 时直接返回成功。</p>
     *
     * @param id 运输任务id
     * @return 成功 data=true；失败返回错误码与原因
     */
    @PutMapping("/transport-task/{id}/arrive")
    Result arrive(@PathVariable(name = "id") Long id);

    /**
     * 获取运输任务分页数据
     *
     * @param dto 查询参数
     * @return 运输任务分页数据
     */
    @PostMapping("/transport-task/page")
    PageResponse<TaskTransportDTO> findByPage(@RequestBody TaskTransportDTO dto);

    /**
     * 根据id获取运输任务信息
     *
     * @param id 运输任务id
     * @return 运输任务信息
     */
    @GetMapping("/transport-task/{id}")
    TaskTransportDTO findById(@PathVariable(name = "id") Long id);

    /**
     * 获取运单列表
     *
     * @param dto 查询条件
     * @return 运单列表
     */
    @PostMapping("/transport-task/list")
    List<TaskTransportDTO> findAll(@RequestBody TaskTransportDTO dto);

    /**
     * 根据运单id或运输任务id获取运输任务列表
     *
     * @param transportOrderId 运单id
     * @param taskTransportId  运输任务id
     * @return 运输任务列表
     */
    @GetMapping("/transport-task/listByOrderIdOrTaskId")
    List<TaskTransportDTO> findAllByOrderIdOrTaskId(@RequestParam(name = "transportOrderId", required = false) Long transportOrderId,
                                                    @RequestParam(name = "taskTransportId", required = false) Long taskTransportId);

    /**
     * 按运单 ID 批量取运输任务（列表页预取，避免逐单调用产生 N+1）。
     *
     * @param transportOrderIds 运单 ID 列表，空集合直接返回空列表
     * @return 运输任务列表
     */
    @PostMapping("/transport-task/listByTransportOrderIds")
    List<TaskTransportDTO> findAllByTransportOrderIds(@RequestBody List<Long> transportOrderIds);

    /**
     * 大屏/仪表盘运输域汇总：今日运单、今日任务、在途/待执行车辆、任务五态计数。
     *
     * @return 运输域汇总统计
     */
    @GetMapping("/transport-task/dashboard/summary")
    TaskDashboardSummaryDTO dashboardSummary();

    /**
     * 近 N 日各车次运输任务量（大屏「各线路运量」柱状图中间数据，线路名由 BFF 补全）。
     *
     * @param days 统计天数（服务端夹紧到 1~30，默认 7）
     * @return 车次任务量列表，按任务量倒序
     */
    @GetMapping("/transport-task/dashboard/trips-volume")
    List<TripsVolumeDTO> dashboardTripsVolume(@RequestParam(name = "days", defaultValue = "7") Integer days);

    /**
     * 超期在途任务扫描（《79》卡 H-2 / DSP-05 ETA，dispatch 定时任务专用）。
     *
     * <p>返回字段：taskId / truckId / planArrivalTime / delayMinutes。
     * 只回最小字段集，调用方仅用于拼 ETA 偏离告警文案。</p>
     *
     * @param thresholdMinutes 超时阈值（分钟），服务端空/非法时按 60 分钟兜底
     * @param limit            单次上限，服务端空时按 500 兜底
     * @return 超期在途任务，按计划到达时间升序
     */
    @GetMapping("/transport-task/internal/eta-overdue")
    List<Map<String, Object>> etaOverdue(@RequestParam(name = "thresholdMinutes", required = false) Long thresholdMinutes,
                                         @RequestParam(name = "limit", required = false) Integer limit);

    /**
     * 改派宽限到期扫描（《85》批 16 第 9 步，dispatch 定时任务专用）。
     *
     * <p>只回登记异常单所需的最小字段集：taskId / truckId / startOrgId / endOrgId /
     * pauseReason / graceUntil / orderIds。</p>
     *
     * @param limit 单次上限，空则按 500 兜底
     * @return 到期未返岗的挂起任务
     */
    @GetMapping("/transport-task/internal/reassign-overdue")
    List<Map<String, Object>> reassignOverdue(@RequestParam(name = "limit", required = false) Integer limit);

    /**
     * 标记某任务的宽限期已处理（清空 grace_until），避免下轮重复扫描/重复登记。
     *
     * @param id 运输任务id
     * @return data=true 表示确有更新；幂等，重复调用为 false
     */
    @PostMapping("/transport-task/internal/reassign-handover/{id}")
    Result reassignHandover(@PathVariable(name = "id") Long id);

    /**
     * 改派挂起中任务列表（《85》批 22 · 管理端「改派联动」面板）。
     *
     * <p>与 {@link #reassignOverdue(Integer)} 同源同字段，差别只在筛选：不限宽限是否到期
     * （未到期宽限、无宽限的故障类、已转人工待跟进的都在内），按 grace_until 升序。</p>
     *
     * <p>graceUntil 为空＝无宽限（车辆故障类）或已转人工。</p>
     *
     * @param limit 单次上限，空则按 500 兜底
     * @return 挂起任务字段集：taskId / truckId / startOrgId / endOrgId / taskStatus /
     *         pauseReason / graceUntil / orderIds
     */
    @GetMapping("/transport-task/internal/reassign-pending")
    List<Map<String, Object>> reassignPending(@RequestParam(name = "limit", required = false) Integer limit);
}
