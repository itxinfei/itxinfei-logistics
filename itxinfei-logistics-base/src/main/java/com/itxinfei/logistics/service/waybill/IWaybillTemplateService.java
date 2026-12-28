package com.itxinfei.logistics.service.waybill;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.entity.waybill.WaybillTemplate;

import java.util.Map;

/**
 * 电子面单模板服务（WD-05 /《104-电子面单MVP规格》§4.3）。
 *
 * <p>模板是租户级资源：所有读写都按 {@code TenantContextHolder} 的当前租户隔离，
 * 不接受调用方传入 tenant_id。租户最多一个默认模板（{@code is_default=1}），
 * 由服务保证唯一性，避免「签收时选到哪条默认」不确定。</p>
 */
public interface IWaybillTemplateService {

    /** 分页列表（按名称模糊；只返回本租户） */
    IPage<WaybillTemplate> page(int page, int pageSize, String name);

    /** 详情（带租户越权校验） */
    WaybillTemplate getById(Long id);

    /**
     * 新增 / 更新模板。
     *
     * @param template id 为空表示新增；name / paperType / htmlContent / isDefault 生效，
     *                 tenantId 一律取当前上下文（传入值被忽略）；updatedAt 由数据库维护
     * @return 保存后的模板（含主键）
     */
    WaybillTemplate save(WaybillTemplateDto template);

    /**
     * 删除模板（逻辑删）。已被面单记录引用的模板不允许删除，需先改为其它模板。
     */
    void remove(Long id);

    /** 设为默认模板（同租户其它模板的 is_default 置 0） */
    WaybillTemplate setDefault(Long id);

    /**
     * 模板预览：用示例数据渲染，响应含 {@code sample=true}。
     * 只示意版式，不代表任何真实订单。
     *
     * @return {@code {html: 渲染结果, sample: true}}
     */
    Map<String, Object> preview(String htmlContent);
}
