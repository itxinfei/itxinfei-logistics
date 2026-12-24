package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.dashboard.NameValueDTO;
import com.itxinfei.logistics.DTO.dashboard.TaskDashboardSummaryDTO;
import com.itxinfei.logistics.DTO.dashboard.TripsVolumeDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 运输任务Feign接口熔断降级
 */
@Slf4j
@Component
public class TransportTaskFeignFallback implements TransportTaskFeign {

    @Override
    public TaskTransportDTO save(TaskTransportDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: save({}), 返回null", dto);
        return null;
    }

    @Override
    public TaskTransportDTO updateById(Long id, TaskTransportDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: updateById({}), 返回null", id);
        return null;
    }

    @Override
    public Result arrive(Long id) {
        // 降级必须返回失败而不是"成功"：司机端据此判定交付前置是否达成，误判成功会让任务停在待确认
        log.warn("远程调用 itxinfei-logistics-work 失败: arrive({}), 到达确认未执行", id);
        return Result.error(503, "itxinfei-logistics-work 不可用，到达确认失败");
    }

    @Override
    public PageResponse<TaskTransportDTO> findByPage(TaskTransportDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findByPage({}), 返回空分页", dto);
        PageResponse<TaskTransportDTO> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(0);
        result.setPages(0L);
        result.setPage(0);
        result.setItems(Collections.emptyList());
        return result;
    }

    @Override
    public TaskTransportDTO findById(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findById({}), 返回null", id);
        return null;
    }

    @Override
    public List<TaskTransportDTO> findAll(TaskTransportDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findAll({}), 返回空列表", dto);
        return Collections.emptyList();
    }

    @Override
    public List<TaskTransportDTO> findAllByOrderIdOrTaskId(Long transportOrderId, Long taskTransportId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findAllByOrderIdOrTaskId(transportOrderId={}, taskTransportId={}), 返回空列表", transportOrderId, taskTransportId);
        return Collections.emptyList();
    }

    @Override
    public List<TaskTransportDTO> findAllByTransportOrderIds(List<Long> transportOrderIds) {
        // 降级为空列表：调用方（客户 BFF 路由批量预取）需自行容忍空结果，装配退化为无运输段而非报错
        log.warn("远程调用 itxinfei-logistics-work 失败: findAllByTransportOrderIds(size={}), 返回空列表",
                transportOrderIds == null ? 0 : transportOrderIds.size());
        return Collections.emptyList();
    }

    @Override
    public TaskDashboardSummaryDTO dashboardSummary() {
        log.warn("远程调用 itxinfei-logistics-work 失败: dashboardSummary(), 返回全 0 汇总");
        TaskDashboardSummaryDTO summary = new TaskDashboardSummaryDTO();
        summary.setTodayTransportOrderCount(0L);
        summary.setTodayTaskCount(0L);
        summary.setInTransitTruckCount(0L);
        summary.setPendingTruckCount(0L);
        // 五态固定顺序补零，前端环形图不缺扇区
        summary.setTaskStatusCounts(java.util.Arrays.asList(
                new NameValueDTO("待执行", 0L),
                new NameValueDTO("进行中", 0L),
                new NameValueDTO("待确认", 0L),
                new NameValueDTO("已完成", 0L),
                new NameValueDTO("已取消", 0L)));
        return summary;
    }

    @Override
    public List<TripsVolumeDTO> dashboardTripsVolume(Integer days) {
        log.warn("远程调用 itxinfei-logistics-work 失败: dashboardTripsVolume(days={}), 返回空列表", days);
        return Collections.emptyList();
    }

    @Override
    public List<Map<String, Object>> etaOverdue(Long thresholdMinutes, Integer limit) {
        // 降级为空列表：dispatch 扫描任务本轮不产生任何 ETA 告警，下一轮 cron 再试，
        // 绝不能用"本地推测"补数据，否则会误报偏离。
        log.warn("远程调用 itxinfei-logistics-work 失败: etaOverdue(thresholdMinutes={}, limit={}), 返回空列表",
                thresholdMinutes, limit);
        return Collections.emptyList();
    }
}
