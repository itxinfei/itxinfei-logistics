package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.WorkSignCompensation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 妥投本地消息补偿表 Mapper（C2 / SIG-006）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-18
 */
@Mapper
public interface WorkSignCompensationMapper extends BaseMapper<WorkSignCompensation> {

    /**
     * 跨租户扫描待补偿行（定时任务专用）。
     *
     * <p>补偿线程没有登录态，走多租户插件会拼出 {@code tenant_id = 0}，导致非默认租户的
     * 待补发行永远扫不到（灰度演练实测：tenant_id=1 的 PENDING 行被漏扫）。此处显式
     * {@code @InterceptorIgnore(tenantLine = "true")} 跨租户查询，上层按每行 tenant_id
     * 绑定上下文后再领取租约和续跑，保证后续读写仍按行租户隔离。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM work_sign_compensation "
            + "WHERE status = 0 AND (next_retry_time IS NULL OR next_retry_time <= #{now}) "
            + "ORDER BY id ASC LIMIT #{limit}")
    List<WorkSignCompensation> selectPendingAcrossTenants(@Param("now") LocalDateTime now,
                                                          @Param("limit") int limit);
}
