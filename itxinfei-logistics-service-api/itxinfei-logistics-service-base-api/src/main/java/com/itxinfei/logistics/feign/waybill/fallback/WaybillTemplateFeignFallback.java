package com.itxinfei.logistics.feign.waybill.fallback;

import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.waybill.WaybillTemplateFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 电子面单模板 Feign 熔断降级（WD-05）。
 *
 * <p>与面单记录同口径：base 不可用时返回明确错误，绝不伪造模板数据
 * （避免"保存成功"的假象让租户以为版式已生效）。</p>
 */
@Slf4j
@Component
public class WaybillTemplateFeignFallback implements WaybillTemplateFeign {

    @Override
    public Result page(int page, int pageSize, String name) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill template page(page={}, pageSize={})，返回降级结果", page, pageSize);
        return Result.error("服务降级，面单模板列表查询失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill template detail({})，返回降级结果", id);
        return Result.error("服务降级，面单模板详情查询失败");
    }

    @Override
    public Result save(WaybillTemplateDto template) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill template save(id={})，返回降级结果",
                template == null ? null : template.getId());
        return Result.error("服务降级，面单模板保存失败");
    }

    @Override
    public Result delete(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill template delete({})，返回降级结果", id);
        return Result.error("服务降级，面单模板删除失败");
    }

    @Override
    public Result setDefault(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill template set-default({})，返回降级结果", id);
        return Result.error("服务降级，设为默认模板失败");
    }

    @Override
    public Result preview(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill template preview，返回降级结果");
        return Result.error("服务降级，模板预览失败");
    }
}
