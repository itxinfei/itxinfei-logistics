package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OutletStockOutbox;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 网点库存待发箱 Mapper。走租户插件自动隔离。
 */
@Mapper
public interface OutletStockOutboxMapper extends BaseMapper<OutletStockOutbox> {

    /**
     * 扫描待投递：status=待发送 且 已到投递时间，按时间升序限量。
     * 补发由 Job 线程执行，租户过滤按 tenant_id 条件显式带上（多租户插件无请求上下文时按当前线程租户）。
     */
    @Select("""
            <script>
            SELECT * FROM oms_outlet_stock_outbox
            WHERE status = #{status}
              AND (next_retry_time IS NULL OR next_retry_time &lt;= #{now})
            ORDER BY next_retry_time ASC, id ASC
            LIMIT #{limit}
            </script>
            """)
    List<OutletStockOutbox> selectPending(@Param("status") int status,
                                          @Param("now") LocalDateTime now,
                                          @Param("limit") int limit);

    /**
     * 置为已发送。
     *
     * @return 影响行数（0=已被并发送出，调用方按需忽略）
     */
    @Update("UPDATE oms_outlet_stock_outbox SET status = #{sentStatus}, sent_time = #{sentTime}, "
            + "update_time = #{sentTime} WHERE id = #{id} AND status = #{pendingStatus}")
    int markSent(@Param("id") Long id,
                 @Param("pendingStatus") int pendingStatus,
                 @Param("sentStatus") int sentStatus,
                 @Param("sentTime") LocalDateTime sentTime);

    /**
     * 记录一次投递失败：retry_count+1，未超限则按退避推迟，超限置发送失败。
     */
    @Update("UPDATE oms_outlet_stock_outbox SET retry_count = retry_count + 1, "
            + "status = #{status}, next_retry_time = #{nextRetryTime}, "
            + "error_msg = #{errorMsg}, update_time = #{now} WHERE id = #{id}")
    int markRetry(@Param("id") Long id,
                  @Param("status") int status,
                  @Param("nextRetryTime") LocalDateTime nextRetryTime,
                  @Param("errorMsg") String errorMsg,
                  @Param("now") LocalDateTime now);
}
