/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 分拣结果 Mapper
 */
package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.EmsSortResult;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface EmsSortResultMapper extends BaseMapper<EmsSortResult> {

    /**
     * 按线路统计已有装车数（R-oms-arch-003）。
     *
     * <p>替代 {@code sortAll} 里逐单 {@code selectCount(eq(lineId))} 的 N+1：一次 GROUP BY 拿到全部线路基数，
     * 供装车序号 load_no = 基数 + 本批已分配数 递增。</p>
     *
     * <p>手写 SQL 不经 MyBatis-Plus 逻辑删除拦截（实体带 {@code @TableLogic deleted}），
     * 故显式带 {@code deleted = 0}，与原 MP selectCount 的口径一致。</p>
     */
    @Select("SELECT line_id AS line_id, COUNT(*) AS total FROM ems_sort_result WHERE deleted = 0 GROUP BY line_id")
    List<Map<String, Object>> countGroupByLine();
}
