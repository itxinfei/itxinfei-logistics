package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.MessageTemplate;
import com.itxinfei.logistics.service.MessageTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 消息/面单模板内部维护接口（P2-2）。
 *
 * <p>管理端经网关 {@code /api/dispatch-service/message-template/**} → web-manager 薄转发调用；
 * 权限码在 web-manager 侧校验（{@code sys:message-template:*}）。</p>
 */
@Slf4j
@RestController
@RequestMapping("message-template")
@Tag(name = "消息模板(内部)")
public class MessageTemplateController {

    @Autowired
    private MessageTemplateService messageTemplateService;

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "scene", required = false) String scene) {
        try {
            com.baomidou.mybatisplus.extension.plugins.pagination.Page<java.util.Map<String, Object>> p =
                    messageTemplateService.page(page, pageSize, keyword, scene);
            Map<String, Object> data = new java.util.LinkedHashMap<>();
            data.put("records", p.getRecords());
            data.put("total", p.getTotal());
            data.put("current", p.getCurrent());
            data.put("size", p.getSize());
            return wrap(data);
        } catch (Exception e) {
            log.error("[消息模板] 分页查询失败", e);
            return Result.error(500, "查询失败，请稍后再试");
        }
    }

    @Operation(summary = "模板详情（含正文全文）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        try {
            return wrap(toDetailMap(messageTemplateService.detail(id)));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[消息模板] 查询详情失败: id={}", id, e);
            return Result.error(500, "查询失败，请稍后再试");
        }
    }

    @Operation(summary = "新增/修改模板")
    @PostMapping
    public Result save(@RequestBody Map<String, Object> body) {
        try {
            MessageTemplate tpl = toEntity(body);
            Long operator = body.get("updateBy") == null ? null : Long.valueOf(String.valueOf(body.get("updateBy")));
            return wrap(toDetailMap(messageTemplateService.save(tpl, operator)));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[消息模板] 保存失败: body={}", body, e);
            return Result.error(500, "保存失败，请稍后再试");
        }
    }

    /**
     * 统一包装成 {@code {code:0, msg:"success", data:...}}：
     * 管理端 request 拦截器只取 {@code data} 字段，Result.ok(map) 的平铺写法会被丢掉。
     */
    private Result wrap(Object data) {
        Result result = Result.ok();
        result.put("data", data);
        return result;
    }

    /** 详情输出：显式字段，避免把内部字段直接透给前端 */
    private Map<String, Object> toDetailMap(MessageTemplate tpl) {
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("id", tpl.getId());
        data.put("tplCode", tpl.getTplCode());
        data.put("tplName", tpl.getTplName());
        data.put("tplScene", tpl.getTplScene());
        data.put("title", tpl.getTitle());
        data.put("content", tpl.getContent());
        data.put("variables", tpl.getVariables());
        data.put("status", tpl.getStatus());
        data.put("remark", tpl.getRemark());
        data.put("updateTime", tpl.getUpdateTime());
        return data;
    }

    /** 请求体转实体：字段白名单，避免前端表单附带字段污染落库 */
    private MessageTemplate toEntity(Map<String, Object> body) {
        if (body == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        MessageTemplate tpl = new MessageTemplate();
        Object id = body.get("id");
        if (id != null && !"".equals(String.valueOf(id))) {
            tpl.setId(Long.valueOf(String.valueOf(id)));
        }
        tpl.setTplCode(text(body, "tplCode"));
        tpl.setTplName(text(body, "tplName"));
        tpl.setTplScene(text(body, "tplScene"));
        tpl.setTitle(text(body, "title"));
        tpl.setContent(text(body, "content"));
        tpl.setVariables(text(body, "variables"));
        tpl.setRemark(text(body, "remark"));
        Object status = body.get("status");
        tpl.setStatus(status == null || "".equals(String.valueOf(status)) ? null : Integer.valueOf(String.valueOf(status)));
        return tpl;
    }

    private String text(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    @Operation(summary = "删除模板（逻辑删除）")
    @PostMapping("/{id}/delete")
    public Result delete(@PathVariable("id") Long id,
                         @RequestParam(value = "operator", required = false) Long operator) {
        try {
            messageTemplateService.delete(id, operator);
            return Result.ok();
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[消息模板] 删除失败: id={}", id, e);
            return Result.error(500, "删除失败，请稍后再试");
        }
    }

    @Operation(summary = "渲染预览（不落库、不发送）")
    @PostMapping("/preview")
    @SuppressWarnings("unchecked")
    public Result preview(@RequestBody Map<String, Object> body) {
        try {
            String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
            Map<String, String> vars = body.get("vars") instanceof Map
                    ? (Map<String, String>) body.get("vars") : null;
            return wrap(messageTemplateService.preview(content, vars));
        } catch (Exception e) {
            log.error("[消息模板] 预览失败", e);
            return Result.error(500, "预览失败，请稍后再试");
        }
    }

    @Operation(summary = "按编码渲染（联调用，可验证线上生效文案）")
    @GetMapping("/render")
    public Result render(@RequestParam("code") String code,
                         @RequestParam Map<String, String> params) {
        try {
            Map<String, String> vars = new java.util.HashMap<>(params);
            vars.remove("code");
            String content = messageTemplateService.render(code, vars);
            if (content == null) {
                return Result.error(404, "未配置启用的模板: " + code);
            }
            return wrap(content);
        } catch (Exception e) {
            log.error("[消息模板] 渲染失败: code={}", code, e);
            return Result.error(500, "渲染失败，请稍后再试");
        }
    }
}