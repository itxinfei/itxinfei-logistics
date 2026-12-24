package com.itxinfei.logistics.service.impl;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.ScheduleJobLogDTO;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.ScheduleJobLogEntity;
import com.itxinfei.logistics.mapper.ScheduleJobLogMapper;
import com.itxinfei.logistics.service.IScheduleJobLogService;
import com.itxinfei.logistics.utils.ConvertUtils;
import org.springframework.stereotype.Service;
import java.util.Map;

@Service
public class ScheduleJobLogServiceImpl extends ServiceImpl<ScheduleJobLogMapper, ScheduleJobLogEntity> implements IScheduleJobLogService {

    @Override
    public IPage<ScheduleJobLogEntity> page(Map<String, Object> params) {
        // 统一走 PageQuery 归一（页码上限 10 万、每页上限 500），并对 String/缺参/非法值容错（R-dispatch-001）
        int[] normalized = PageQuery.normalize(toNumber(params.get("page")), toNumber(params.get("pageSize")));
        IPage<ScheduleJobLogEntity> page = new Page<>(normalized[0], normalized[1]);

        LambdaQueryWrapper<ScheduleJobLogEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(params.containsKey("jobId"), ScheduleJobLogEntity::getJobId, params.get("jobId"));
        wrapper.orderByDesc(ScheduleJobLogEntity::getCreateTime);
        return this.baseMapper.selectPage(page,wrapper);
    }

    /**
     * 分页参数可能是 String / Integer / Long，统一安全转 Number；空白与非数字返回 null，交给 {@link PageQuery} 兜默认值。
     */
    private static Number toNumber(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number number) {
            return number;
        }
        try {
            return Long.valueOf(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private QueryWrapper<ScheduleJobLogEntity> getWrapper(Map<String, Object> params) {
        Object jobId = params.get("jobId");

        QueryWrapper<ScheduleJobLogEntity> wrapper = new QueryWrapper<>();
        wrapper.eq(jobId != null, "job_id", jobId);

        return wrapper;
    }

    @Override
    public ScheduleJobLogDTO get(Long id) {
        ScheduleJobLogEntity entity = baseMapper.selectById(id);

        return ConvertUtils.sourceToTarget(entity, ScheduleJobLogDTO.class);
    }

}
