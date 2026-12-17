package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 消息/面单模板内部 Feign（P2-2）。
 *
 * <p>模板由 itxinfei-logistics-dispatch 持有（短信发送链路在同服务），管理端只在 web-manager 做薄转发 + 权限码校验，
 * 契约与 {@code com.itxinfei.logistics.controller.ManagerMessageTemplateController} 一致。</p>
 */
@FeignClient(name = "itxinfei-logistics-dispatch", path = "/message-template")
public interface MessageTemplateFeign {

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "keyword", required = false) String keyword,
                @RequestParam(value = "scene", required = false) String scene);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    @PostMapping
    Result save(@RequestBody Map<String, Object> body);

    @PostMapping("/{id}/delete")
    Result delete(@PathVariable("id") Long id, @RequestParam(value = "operator", required = false) Long operator);

    @PostMapping("/preview")
    Result preview(@RequestBody Map<String, Object> body);
}