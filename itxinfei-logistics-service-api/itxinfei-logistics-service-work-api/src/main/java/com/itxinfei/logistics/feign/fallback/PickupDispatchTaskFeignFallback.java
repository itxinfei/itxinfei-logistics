package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 取派件任务Feign接口熔断降级
 */
@Slf4j
@Component
public class PickupDispatchTaskFeignFallback implements PickupDispatchTaskFeign {

    @Override
    public TaskPickupDispatchDTO save(TaskPickupDispatchDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: save({}), 返回null", dto);
        return null;
    }

    @Override
    public TaskPickupDispatchDTO updateById(Long id, TaskPickupDispatchDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: updateById({}), 返回null", id);
        return null;
    }

    @Override
    public PageResponse<TaskPickupDispatchDTO> findByPage(TaskPickupDispatchDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findByPage({}), 返回空分页", dto);
        PageResponse<TaskPickupDispatchDTO> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(0);
        result.setPages(0L);
        result.setPage(0);
        result.setItems(Collections.emptyList());
        return result;
    }

    @Override
    public TaskPickupDispatchDTO findById(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findById({}), 返回null", id);
        return null;
    }

    @Override
    public List<TaskPickupDispatchDTO> findAll(TaskPickupDispatchDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findAll({}), 返回空列表", dto);
        return Collections.emptyList();
    }

    @Override
    public TaskPickupDispatchDTO findByOrderId(Long orderId, Integer taskType) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findByOrderId(orderId={}, taskType={}), 返回null", orderId, taskType);
        return null;
    }

    @Override
    public AutoDispatchResultDTO autoAssign(Integer limit) {
        log.warn("远程调用 itxinfei-logistics-work 失败: autoAssign(limit={}), 返回空结果", limit);
        return new AutoDispatchResultDTO();
    }

    @Override
    public Result grabTask(Long id, Long courierId, Long orgId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: grabTask(id={}, courierId={}, orgId={})", id, courierId, orgId);
        return Result.error("服务降级，抢单未执行，请稍后重试");
    }
}
