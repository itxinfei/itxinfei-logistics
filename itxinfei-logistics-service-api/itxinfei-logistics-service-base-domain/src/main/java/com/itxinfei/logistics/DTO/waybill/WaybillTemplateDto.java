package com.itxinfei.logistics.DTO.waybill;

import lombok.Data;

/**
 * 面单模板保存入参（WD-05 /《104》§4.3）—— 跨服务契约层。
 *
 * <p>只承载「操作人可改」的字段：{@code tenantId} 由服务端从租户上下文取，不接受传入；
 * {@code id} 为空表示新增。纸张类型当前仅支持 1（热敏 100x150）。</p>
 */
@Data
public class WaybillTemplateDto {

    /** 模板ID；为空=新增，非空=更新 */
    private Long id;

    /** 模板名（必填，同租户唯一） */
    private String name;

    /** 纸张类型 1 热敏 100x150 */
    private Integer paperType;

    /** HTML + Freemarker 模板原文（必填，保存前做语法校验） */
    private String htmlContent;

    /** 是否设为默认模板 1是 0否；置 1 时同租户其它模板自动取消默认 */
    private Integer isDefault;
}
