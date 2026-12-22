package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 客服工单 Mapper（C19）。
 *
 * <p>批① 仅基础 CRUD（继承 BaseMapper）。KPI 取数 {@code count-by-driver}、超期扫描等
 * 自定义 SQL 随批②（BFF + 回写）补充。</p>
 */
@Mapper
public interface OmsComplaintOrderMapper extends BaseMapper<OmsComplaintOrder> {
}
