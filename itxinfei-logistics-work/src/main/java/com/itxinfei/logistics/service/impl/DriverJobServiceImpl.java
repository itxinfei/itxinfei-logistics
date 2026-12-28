package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.service.IDriverJobService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
public class DriverJobServiceImpl extends
        ServiceImpl<DriverJobMapper, DriverJob> implements IDriverJobService {

    /** 站内信投递（《79》卡 C / MSG-03）：派单/改派生成"调度指令"，失败只告警不阻断派单 */
    @Autowired
    private NotifyFeign notifyFeign;

    @Override
    public DriverJob saveDriverJob(DriverJob driverJob) {
        // Long 雪花主键由 @TableId(ASSIGN_ID) 自动生成，无需手工 setId
        // work 未配 MetaObjectHandler（仅 auth 有），建单入口一律自带时间，避免落库 NULL
        LocalDateTime now = LocalDateTime.now();
        driverJob.setCreateTime(now);
        driverJob.setUpdateTime(now);
        driverJob.setStatus(DriverJobStatus.PENDING.getCode());
        save(driverJob);
        pushDispatchNotify(driverJob);
        return driverJob;
    }

    /**
     * 派单/改派后给司机投一条"调度指令"，要求回执（司机端点"确认收到"）。
     *
     * <p>幂等口径：business_type=DRIVER_JOB + business_id=作业ID + node=DISPATCH + 接收司机，
     * 同一个司机重复派同一作业不会重复打扰；改派给另一名司机因接收人不同会正常再发一条。
     * 通知属辅助通道，任何异常只记日志——派单本身已经入库，不能因为消息没发出去而失败。</p>
     */
    private void pushDispatchNotify(DriverJob job) {
        try {
            if (job.getId() == null || job.getDriverId() == null) {
                return;
            }
            String content = "调度派单：作业号 " + job.getId()
                    + (job.getTaskTransportId() != null ? "，运输任务 " + job.getTaskTransportId() : "")
                    + "。请核对任务后在司机端点击“确认收到”。";
            Boolean delivered = notifyFeign.push(1, job.getDriverId(), 2, "DRIVER_JOB", job.getId(),
                    "DISPATCH", "新的调度指令", content, true);
            log.info("[站内信] 调度指令投递: jobId={}, driverId={}, 新投递={}",
                    job.getId(), job.getDriverId(), delivered);
        } catch (Exception e) {
            log.warn("[站内信] 调度指令投递失败（不影响派单）: jobId={}, driverId={}",
                    job.getId(), job.getDriverId(), e);
        }
    }

    @Override
    public IPage<DriverJob> findByPage(Integer page, Integer pageSize, Long id, Long driverId,
                                       Integer status, Long taskTransportId) {
        Page<DriverJob> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<DriverJob> wrapper = new LambdaQueryWrapper<>();
        if (id != null) {
            wrapper.eq(DriverJob::getId, id);
        }
        if (driverId != null) {
            wrapper.eq(DriverJob::getDriverId, driverId);
        }
        if (status != null) {
            wrapper.eq(DriverJob::getStatus, status);
        }
        if (taskTransportId != null) {
            wrapper.eq(DriverJob::getTaskTransportId, taskTransportId);
        }
        wrapper.orderByAsc(DriverJob::getCreateTime);
        return page(iPage, wrapper);
    }

    @Override
    public List<DriverJob> findAll(List<Long> ids, Long id, Long driverId, Integer status,
                                   Long taskTransportId) {
        LambdaQueryWrapper<DriverJob> wrapper = new LambdaQueryWrapper<>();
        if (ids != null && !ids.isEmpty()) {
            wrapper.in(DriverJob::getId, ids);
        }
        if (id != null) {
            wrapper.eq(DriverJob::getId, id);
        }
        if (driverId != null) {
            wrapper.eq(DriverJob::getDriverId, driverId);
        }
        if (status != null) {
            wrapper.eq(DriverJob::getStatus, status);
        }
        if (taskTransportId != null) {
            wrapper.eq(DriverJob::getTaskTransportId, taskTransportId);
        }
        wrapper.orderByDesc(DriverJob::getCreateTime);
        return list(wrapper);
    }

    @Override
    public List<DriverJob> findAllByTaskTransportIds(List<Long> taskTransportIds) {
        // 空集合不打库：IN () 是非法 SQL，且列表首屏可能一条都没有
        if (taskTransportIds == null || taskTransportIds.isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<DriverJob> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(DriverJob::getTaskTransportId, taskTransportIds);
        wrapper.orderByAsc(DriverJob::getCreateTime);
        return list(wrapper);
    }
}
