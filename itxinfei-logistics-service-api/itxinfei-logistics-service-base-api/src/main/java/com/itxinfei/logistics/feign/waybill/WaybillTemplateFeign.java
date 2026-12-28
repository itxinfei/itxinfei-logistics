package com.itxinfei.logistics.feign.waybill;

import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.waybill.fallback.WaybillTemplateFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 电子面单模板 Feign（WD-05 /《104》§4.3）—— 管理端 BFF → itxinfei-logistics-base。
 *
 * <p>与 {@link WaybillFeign} 同服务不同前缀，按资源拆接口（与 transportLine/trips 同惯例）。</p>
 */
@FeignClient(value = "itxinfei-logistics-base", fallback = WaybillTemplateFeignFallback.class, path = "/waybill/template")
@Hidden
public interface WaybillTemplateFeign {

    /** 模板分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", defaultValue = "1") int page,
                @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                @RequestParam(value = "name", required = false) String name);

    /** 模板详情 */
    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    /** 新增 / 更新（含语法校验） */
    @PostMapping("/save")
    Result save(@RequestBody WaybillTemplateDto template);

    /** 删除（被面单引用时拒绝） */
    @PostMapping("/delete/{id}")
    Result delete(@PathVariable("id") Long id);

    /** 设为默认模板 */
    @PostMapping("/set-default/{id}")
    Result setDefault(@PathVariable("id") Long id);

    /** 预览（示例数据） */
    @PostMapping("/preview")
    Result preview(@RequestBody Map<String, Object> body);
}
