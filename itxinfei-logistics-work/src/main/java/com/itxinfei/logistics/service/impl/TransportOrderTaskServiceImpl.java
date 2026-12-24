package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.TransportOrderTask;
import com.itxinfei.logistics.mapper.TransportOrderTaskMapper;
import com.itxinfei.logistics.service.ITransportOrderTaskService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运单、运输任务关系服务实现类
 */
@Slf4j
@Service
public class TransportOrderTaskServiceImpl extends
        ServiceImpl<TransportOrderTaskMapper, TransportOrderTask>
        implements ITransportOrderTaskService {

    @Override
    public void batchSaveTransportOrder(List<TransportOrderTask> transportOrderTaskList) {
        if (transportOrderTaskList == null || transportOrderTaskList.isEmpty()) {
            return;
        }
        // 同批按 (taskId, transportOrderId) 去重，避免请求内重复直接撞 uk_order_task
        Map<String, TransportOrderTask> distinct = new LinkedHashMap<>();
        for (TransportOrderTask e : transportOrderTaskList) {
            distinct.putIfAbsent(e.getTaskId() + ":" + e.getTransportOrderId(), e);
        }
        // 逐条插入：并发下对方已写入同一关联时撞 uk，捕获后跳过即幂等成功；
        // 调用方（updateWithRelations / confirm）都是先删本方旧行再插，重复即等效成功
        for (TransportOrderTask e : distinct.values()) {
            try {
                baseMapper.insert(e);
            } catch (DuplicateKeyException dup) {
                log.info("运单任务关联并发写入触发唯一键（已存在，跳过）: taskId={}, transportOrderId={}",
                        e.getTaskId(), e.getTransportOrderId());
            }
        }
    }

    @Override
    public IPage<TransportOrderTask> findByPage(Integer page, Integer pageSize,
                                                Long transportOrderId, Long taskId) {
        Page<TransportOrderTask> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<TransportOrderTask> wrapper = new LambdaQueryWrapper<>();
        if (transportOrderId != null) {
            wrapper.eq(TransportOrderTask::getTransportOrderId, transportOrderId);
        }
        if (taskId != null) {
            wrapper.eq(TransportOrderTask::getTaskId, taskId);
        }
        return page(iPage, wrapper);
    }

    @Override
    public List<TransportOrderTask> findAll(Long transportOrderId, Long taskId) {
        LambdaQueryWrapper<TransportOrderTask> wrapper = new LambdaQueryWrapper<>();
        if (transportOrderId != null) {
            wrapper.eq(TransportOrderTask::getTransportOrderId, transportOrderId);
        }
        if (taskId != null) {
            wrapper.eq(TransportOrderTask::getTaskId, taskId);
        }
        wrapper.orderByAsc(TransportOrderTask::getId);
        return list(wrapper);
    }

    @Override
    public List<TransportOrderTask> findAllByOrderIds(List<Long> transportOrderIds) {
        // 空集合守卫：MP 对空 in() 会生成 IN ()，MySQL 直接 1064
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            return new ArrayList<>();
        }
        LambdaQueryWrapper<TransportOrderTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(TransportOrderTask::getTransportOrderId, transportOrderIds);
        wrapper.orderByAsc(TransportOrderTask::getId);
        return list(wrapper);
    }

    @Override
    public Integer count(Long transportOrderId, Long taskId) {
        LambdaQueryWrapper<TransportOrderTask> wrapper = new LambdaQueryWrapper<>();
        if (transportOrderId != null) {
            wrapper.eq(TransportOrderTask::getTransportOrderId, transportOrderId);
        }
        if (taskId != null) {
            wrapper.eq(TransportOrderTask::getTaskId, taskId);
        }
        // 直接走 baseMapper，避免旧代码 count(wrapper) 自调用递归
        return Math.toIntExact(baseMapper.selectCount(wrapper));
    }

    @Override
    public void del(Long transportOrderId, Long taskId) {
        if (transportOrderId == null && taskId == null) {
            throw new IllegalArgumentException("transportOrderId 和 taskId 不能同时为空");
        }
        LambdaQueryWrapper<TransportOrderTask> wrapper = new LambdaQueryWrapper<>();
        if (transportOrderId != null) {
            wrapper.eq(TransportOrderTask::getTransportOrderId, transportOrderId);
        }
        if (taskId != null) {
            wrapper.eq(TransportOrderTask::getTaskId, taskId);
        }
        remove(wrapper);
    }
}
