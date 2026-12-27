package com.itxinfei.logistics.mapper.waybill;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 电子面单记录 Mapper（A-5）
 */
@Mapper
public interface WaybillRecordMapper extends BaseMapper<WaybillRecord> {

    /**
     * 补偿任务专用：捞 pdf_url 为空、未删除、created_at 在回看窗口内的记录。
     *
     * <p>定时任务线程没有租户上下文，故 {@code @InterceptorIgnore(tenantLine = "true")} 关闭租户条件；
     * 调用方必须逐条按记录自身 tenant_id 重建上下文后再渲染，不得跨租户取数。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT id, tenant_id, order_no, transport_order_no, template_id, status, pdf_url,
                   html_content, print_count, last_print_at, last_print_by, sign_image_url,
                   created_at, updated_at, deleted
            FROM waybill_record
            WHERE pdf_url IS NULL AND deleted = 0 AND created_at >= #{since}
            ORDER BY id
            LIMIT #{limit}
            """)
    List<WaybillRecord> selectPendingPdf(@Param("since") LocalDateTime since, @Param("limit") int limit);
}
