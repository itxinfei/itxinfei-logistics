package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OmsComplaintKpiOutbox;
import org.apache.ibatis.annotations.Mapper;

/**
 * 工单关闭 → 司机 KPI 回写本地消息表 Mapper（C19）。
 */
@Mapper
public interface OmsComplaintKpiOutboxMapper extends BaseMapper<OmsComplaintKpiOutbox> {
}
