package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.MessageTemplateFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端消息/面单模板维护（P2-2）—— 薄转发至 itxinfei-logistics-dispatch，
 * 网关前缀 {@code /api/manager/message-template}。权限码具体码禁通配。
 */
@RestController
@RequestMapping("message-template")
@RequiredArgsConstructor
@Tag(name = "消息模板维护")
public class ManagerMessageTemplateController {

    private final MessageTemplateFeign messageTemplateFeign;

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    @SaCheckPermission("sys:message-template:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "scene", required = false) String scene) {
        return messageTemplateFeign.page(page, pageSize, keyword, scene);
    }

    @Operation(summary = "模板详情（含正文全文）")
    @GetMapping("/{id}")
    @SaCheckPermission("sys:message-template:detail")
    public Result detail(@PathVariable("id") Long id) {
        return messageTemplateFeign.detail(id);
    }

    @Operation(summary = "新增/修改模板")
    @PostMapping
    @SaCheckPermission("sys:message-template:save")
    public Result save(@RequestBody Map<String, Object> body) {
        if (StpUtil.isLogin()) {
            body.put("updateBy", StpUtil.getLoginIdAsLong());
        }
        return messageTemplateFeign.save(body);
    }

    @Operation(summary = "删除模板")
    @PostMapping("/{id}/delete")
    @SaCheckPermission("sys:message-template:delete")
    public Result delete(@PathVariable("id") Long id) {
        Long operator = StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
        return messageTemplateFeign.delete(id, operator);
    }

    @Operation(summary = "渲染预览（不发送）")
    @PostMapping("/preview")
    @SaCheckPermission("sys:message-template:save")
    public Result preview(@RequestBody Map<String, Object> body) {
        return messageTemplateFeign.preview(body);
    }
}