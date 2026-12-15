package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 异常理赔 Mapper（EXC-01）
 */
@Mapper
public interface OmsExceptionClaimMapper extends BaseMapper<OmsExceptionClaim> {

    /**
     * 扫描「未结 + 已过结案时限」的理赔单（《79》卡 B ②，每日升级提醒 Job 用）。
     *
     * <p>为什么必须跳过多租户插件：这是后台扫描任务，线程里没有登录态与租户头，
     * 拦截器会回落 tenant_id=0，非 0 租户的理赔单一单都扫不到（表现为「任务成功但什么都没做」）。
     * 跨租户取回后由调用方按每条记录的 tenantId 逐条绑定租户，再发站内信。</p>
     *
     * <p>status 条件与 {@code ExceptionClaimServiceImpl#OPEN_STATUSES} 一致：
     * 1 登记 / 2 已定责 属未结，3 已赔付 / 4 已取消 不算超期。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM oms_exception_claim "
            + "WHERE deleted = 0 AND deadline IS NOT NULL AND deadline < #{now} "
            + "AND status IN (1, 2) "
            + "ORDER BY deadline ASC")
    List<OmsExceptionClaim> selectOverdueForScan(@Param("now") LocalDateTime now);
}
