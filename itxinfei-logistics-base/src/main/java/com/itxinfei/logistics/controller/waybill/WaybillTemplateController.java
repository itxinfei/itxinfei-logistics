package com.itxinfei.logistics.controller.waybill;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.waybill.WaybillTemplate;
import com.itxinfei.logistics.service.waybill.IWaybillTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 电子面单模板内部接口（WD-05 /《104》§4.3）—— base 域，网关无 /api/base 路由，
 * 只经服务发现被 web-manager 调用（权限码在 BFF 对外端点上校验，与面单记录同口径）。
 *
 * <p>路径前缀 {@code waybill/template} 与 {@link WaybillController} 的记录端点
 * （{@code /page}、/{@code id}）段数不同，不冲突。</p>
 */
@Slf4j
@RestController
@RequestMapping("waybill/template")
@Tag(name = "电子面单模板（内部）")
public class WaybillTemplateController {

    private final IWaybillTemplateService templateService;

    public WaybillTemplateController(IWaybillTemplateService templateService) {
        this.templateService = templateService;
    }

    @Operation(summary = "模板分页列表")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", defaultValue = "1") int page,
                       @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                       @RequestParam(value = "name", required = false) String name) {
        IPage<WaybillTemplate> result = templateService.page(page, pageSize, name);
        return Result.ok().put("data", result.getRecords())
                .put("total", result.getTotal())
                .put("pages", result.getPages())
                .put("current", result.getCurrent())
                .put("size", result.getSize());
    }

    @Operation(summary = "模板详情")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        return Result.ok().put("data", templateService.getById(id));
    }

    @Operation(summary = "新增 / 更新模板（含语法校验）")
    @PostMapping("/save")
    public Result save(@RequestBody WaybillTemplateDto template) {
        return Result.ok().put("data", templateService.save(template));
    }

    @Operation(summary = "删除模板（被面单引用时拒绝）")
    @PostMapping("/delete/{id}")
    public Result delete(@PathVariable("id") Long id) {
        templateService.remove(id);
        return Result.ok();
    }

    @Operation(summary = "设为默认模板")
    @PostMapping("/set-default/{id}")
    public Result setDefault(@PathVariable("id") Long id) {
        return Result.ok().put("data", templateService.setDefault(id));
    }

    @Operation(summary = "模板预览（示例数据，仅示意版式）")
    @PostMapping("/preview")
    public Result preview(@RequestBody(required = false) Map<String, Object> body) {
        String htmlContent = body == null ? null : (String) body.get("htmlContent");
        return Result.ok().put("data", templateService.preview(htmlContent));
    }
}
