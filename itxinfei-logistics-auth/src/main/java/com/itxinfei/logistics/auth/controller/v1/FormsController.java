package com.itxinfei.logistics.auth.controller.v1;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.auth.common.v1.ApiResult;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.service.v1.FormsService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 动态表单接口（《113》），契约与前端 {@code src/api/form} 一一对应。
 *
 * <p>对外路径 {@code /api/v1/forms/**}，经网关 StripPrefix=2 后落在本类 {@code /forms} 前缀下。
 * 定义管理挂 form:* 权限码，渲染/分页登录即可；{@code /forms/public/**} 匿名放行
 * （SaTokenConfigure 白名单 + isPublic 总开关 + IP 限流）。</p>
 */
@RestController
@RequestMapping("/forms")
@RequiredArgsConstructor
public class FormsController {

    private final FormsService formsService;

    // ==================== 定义 ====================

    /** 表单定义分页 */
    @GetMapping
    public ApiResult<PageResult<Map<String, Object>>> page(
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
            @RequestParam(value = "keywords", required = false) String keywords,
            @RequestParam(value = "status", required = false) Integer status,
            @RequestParam(value = "category", required = false) String category) {
        return ApiResult.success(formsService.page(pageNum, pageSize, keywords, status, category));
    }

    /** 工作流设计器表单下拉（仅已发布 workflow 类） */
    @GetMapping("/options")
    public ApiResult<List<Map<String, Object>>> workflowOptions() {
        return ApiResult.success(formsService.workflowOptions());
    }

    /** AI 生成表单规则（开关走 sys_config，默认关=404） */
    @PostMapping("/ai-generate")
    @SaCheckPermission("form:definition:create")
    public ApiResult<String> aiGenerate(@RequestBody Map<String, Object> body) {
        Object desc = body == null ? null : body.get("description");
        return ApiResult.success(formsService.aiGenerate(desc == null ? "" : desc.toString()));
    }

    /** 编辑回显 */
    @GetMapping("/{id}/form")
    public ApiResult<Map<String, Object>> formData(@PathVariable Long id) {
        return ApiResult.success(formsService.formData(id));
    }

    /** 新增表单定义 */
    @PostMapping
    @SaCheckPermission("form:definition:create")
    public ApiResult<String> create(@RequestBody Map<String, Object> body) {
        return ApiResult.success(formsService.create(body));
    }

    /** 修改表单定义（设计器保存规则，version+1） */
    @PutMapping("/{id}")
    @SaCheckPermission("form:definition:update")
    public ApiResult<Void> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        formsService.update(id, body);
        return ApiResult.success();
    }

    /** 批量删除（被流程定义绑定时 409） */
    @DeleteMapping("/{ids}")
    @SaCheckPermission("form:definition:delete")
    public ApiResult<Void> delete(@PathVariable String ids) {
        formsService.deleteByIds(ids);
        return ApiResult.success();
    }

    /** 发布 */
    @PutMapping("/{id}/publish")
    @SaCheckPermission("form:definition:update")
    public ApiResult<Void> publish(@PathVariable Long id) {
        formsService.publish(id);
        return ApiResult.success();
    }

    /** 停用 */
    @PutMapping("/{id}/disable")
    @SaCheckPermission("form:definition:update")
    public ApiResult<Void> disable(@PathVariable Long id) {
        formsService.disable(id);
        return ApiResult.success();
    }

    // ==================== 渲染 ====================

    /** 登录渲染（发起流程/填写页按 formKey 加载，仅已发布） */
    @GetMapping("/{formKey}/render")
    public ApiResult<Map<String, Object>> render(@PathVariable String formKey) {
        return ApiResult.success(formsService.render(formKey));
    }

    /** 匿名公开渲染（分享链接，isPublic 开关） */
    @GetMapping("/public/{formKey}/render")
    public ApiResult<Map<String, Object>> publicRender(@PathVariable String formKey) {
        return ApiResult.success(formsService.publicRender(formKey));
    }

    // ==================== 数据 ====================

    /** 数据分页（formKey 可空=全量；精确路径须声明在 /{formKey}/data 之前） */
    @GetMapping("/data/page")
    @SaCheckPermission("form:data:list")
    public ApiResult<PageResult<Map<String, Object>>> dataPageGlobal(
            @RequestParam(value = "formKey", required = false) String formKey,
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize) {
        return ApiResult.success(formsService.dataPage(formKey, pageNum, pageSize));
    }

    /** 数据分页（formKey 过滤） */
    @GetMapping("/{formKey}/data")
    @SaCheckPermission("form:data:list")
    public ApiResult<PageResult<Map<String, Object>>> dataPage(
            @PathVariable String formKey,
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize) {
        return ApiResult.success(formsService.dataPage(formKey, pageNum, pageSize));
    }

    /** 登录提交（版本快照） */
    @PostMapping("/{formKey}/data")
    public ApiResult<Void> submit(@PathVariable String formKey, @RequestBody Map<String, Object> data) {
        formsService.submit(formKey, data);
        return ApiResult.success();
    }

    /** 匿名公开提交（isPublic + IP 限流） */
    @PostMapping("/public/{formKey}/data")
    public ApiResult<Void> submitPublic(@PathVariable String formKey,
                                        HttpServletRequest request,
                                        @RequestBody Map<String, Object> data) {
        formsService.submitPublic(formKey, clientIp(request), data);
        return ApiResult.success();
    }

    /** 数据详情（含提交时版本快照，回显只读） */
    @GetMapping("/{formKey}/data/{dataId}")
    @SaCheckPermission("form:data:list")
    public ApiResult<Map<String, Object>> dataDetail(@PathVariable String formKey, @PathVariable Long dataId) {
        return ApiResult.success(formsService.dataDetail(formKey, dataId));
    }

    /** 批量删除数据 */
    @DeleteMapping("/{formKey}/data/{ids}")
    @SaCheckPermission("form:data:delete")
    public ApiResult<Void> deleteData(@PathVariable String formKey, @PathVariable String ids) {
        formsService.deleteData(formKey, ids);
        return ApiResult.success();
    }

    // ==================== 发布向导菜单 ====================

    /** 回显已生成的入口菜单（无则 null） */
    @GetMapping("/{id}/menu")
    public ApiResult<Map<String, Object>> getMenu(@PathVariable Long id) {
        return ApiResult.success(formsService.getMenu(id));
    }

    /** 生成/更新入口菜单（事务内建目录+菜单+角色授权） */
    @PostMapping("/{id}/menu")
    @SaCheckPermission("form:definition:update")
    public ApiResult<Void> saveMenu(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        formsService.saveMenu(id, body);
        return ApiResult.success();
    }

    /** 真实客户端 IP（网关 X-Forwarded-For 第一跳），兜底 remoteAddr */
    private static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
