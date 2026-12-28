package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.feign.waybill.WaybillFeign;
import com.itxinfei.logistics.feign.waybill.WaybillTemplateFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 管理端电子面单（A-5 /《104》§4.2）—— 薄转发至 itxinfei-logistics-base。
 *
 * <p>对外路径（网关 StripPrefix=2）：{@code /api/manager/waybill/list}、
 * {@code /{id}}、{@code /{id}/pdf}、{@code /{id}/print}、{@code /{orderId}/regenerate}。</p>
 *
 * <p>权限码：查看 {@code waybill:view}（菜单 25901）；打印与补打 {@code waybill:print}（25902）；
 * 模板保存/设默认 {@code waybill:template:save}、模板删除 {@code waybill:template:delete}（25904/25905，WD-05）。
 * PDF 出参是 application/pdf 原始流；base 降级或渲染失败返回空数组时统一转 503 + JSON，
 * 绝不把空内容当 PDF 回给浏览器（前端会把空白页当成"面单生成成功"）。</p>
 */
@RestController
@RequestMapping("waybill")
@RequiredArgsConstructor
@Tag(name = "电子面单（管理端）")
public class ManagerWaybillController {

    private final WaybillFeign waybillFeign;
    private final WaybillTemplateFeign waybillTemplateFeign;

    @Operation(summary = "面单分页列表")
    @GetMapping("/list")
    @SaCheckPermission("waybill:view")
    public Result list(@RequestParam(value = "page", defaultValue = "1") int page,
                       @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                       @RequestParam(value = "orderNo", required = false) String orderNo,
                       @RequestParam(value = "status", required = false) Integer status) {
        return waybillFeign.page(page, pageSize, orderNo, status);
    }

    @Operation(summary = "面单详情（含脱敏 HTML）")
    @GetMapping("/{id}")
    @SaCheckPermission("waybill:view")
    public Result detail(@PathVariable("id") Long id) {
        return waybillFeign.detail(id);
    }

    @Operation(summary = "下载面单 PDF")
    @GetMapping("/{id}/pdf")
    @SaCheckPermission("waybill:view")
    public ResponseEntity<?> pdf(@PathVariable("id") Long id) {
        byte[] bytes = waybillFeign.pdf(id);
        if (bytes == null || bytes.length == 0) {
            // 空内容不是 PDF：明确失败，避免前端把空白下载当成功
            String body = "{\"code\":503,\"msg\":\"面单 PDF 生成失败或暂不可用，请稍后重试\"}";
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body.getBytes(StandardCharsets.UTF_8));
        }
        String filename = URLEncoder.encode("waybill-" + id + ".pdf", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(bytes);
    }

    @Operation(summary = "打印面单（状态置 PRINTED，次数+1）")
    @PostMapping("/{id}/print")
    @SaCheckPermission("waybill:print")
    public Result print(@PathVariable("id") Long id) {
        return waybillFeign.print(id);
    }

    @Operation(summary = "补打历史面单（主动重生成，幂等）")
    @PostMapping("/{orderId}/regenerate")
    @SaCheckPermission("waybill:print")
    public Result regenerate(@PathVariable("orderId") Long orderId) {
        return waybillFeign.generate(orderId, null, null);
    }

    // ==================== 模板管理（WD-05，菜单 25903） ====================

    @Operation(summary = "面单模板分页列表")
    @GetMapping("/template/page")
    @SaCheckPermission("waybill:view")
    public Result templatePage(@RequestParam(value = "page", defaultValue = "1") int page,
                               @RequestParam(value = "pageSize", defaultValue = "10") int pageSize,
                               @RequestParam(value = "name", required = false) String name) {
        return waybillTemplateFeign.page(page, pageSize, name);
    }

    @Operation(summary = "面单模板详情")
    @GetMapping("/template/{id}")
    @SaCheckPermission("waybill:view")
    public Result templateDetail(@PathVariable("id") Long id) {
        return waybillTemplateFeign.detail(id);
    }

    @Operation(summary = "新增 / 更新面单模板（含 Freemarker 语法校验）")
    @PostMapping("/template/save")
    @SaCheckPermission("waybill:template:save")
    public Result templateSave(@RequestBody WaybillTemplateDto template) {
        return waybillTemplateFeign.save(template);
    }

    @Operation(summary = "删除面单模板（被面单引用时拒绝）")
    @PostMapping("/template/delete/{id}")
    @SaCheckPermission("waybill:template:delete")
    public Result templateDelete(@PathVariable("id") Long id) {
        return waybillTemplateFeign.delete(id);
    }

    @Operation(summary = "设为默认面单模板")
    @PostMapping("/template/set-default/{id}")
    @SaCheckPermission("waybill:template:save")
    public Result templateSetDefault(@PathVariable("id") Long id) {
        return waybillTemplateFeign.setDefault(id);
    }

    @Operation(summary = "面单模板预览（示例数据，仅示意版式）")
    @PostMapping("/template/preview")
    @SaCheckPermission("waybill:template:save")
    public Result templatePreview(@RequestBody(required = false) Map<String, Object> body) {
        return waybillTemplateFeign.preview(body);
    }
}
