package com.itxinfei.logistics.entity.waybill;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 电子面单模板（A-5 /《104-电子面单MVP规格》§4.3）
 *
 * <p>htmlContent 为 Freemarker 模板，渲染模型字段见 {@code WaybillPdfRenderer}；
 * 模板只允许使用脱敏后的展示值（PI-01），库内不落明文。</p>
 */
@Data
@TableName("waybill_template")
public class WaybillTemplate {

    /** 纸张类型：热敏 100x150 */
    public static final int PAPER_THERMAL_100X150 = 1;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID（多租户隔离，见《98》§6.2.2） */
    private Long tenantId;

    /** 模板名 */
    private String name;

    /** 纸张类型 1 热敏 100x150 */
    private Integer paperType;

    /** HTML 模板（Freemarker） */
    private String htmlContent;

    /** 是否默认模板 1是 0否 */
    private Integer isDefault;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
