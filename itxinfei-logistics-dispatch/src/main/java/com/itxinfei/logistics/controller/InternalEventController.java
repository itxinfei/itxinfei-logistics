package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.mq.EventPublishCmd;
import com.itxinfei.logistics.service.IEventOutboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部领域事件端点（D13 outbox）
 *
 * <p>供无数据源的 BFF（courier/customer）经 Feign 调用：{@code /internal/**} 不经网关暴露
 * （网关无此路由），且不参与 Sa-Token 登录校验（dispatch ConfigurationSupport 已排除）。</p>
 *
 * <p>发布接口不把「暂未送达」当错误返回——只要已落待发箱即视为接收成功，
 * 投递可靠性由 outbox 补偿保证，避免上游因抖动重推造成重复消费。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@RestController
@RequestMapping("/internal/event")
@Tag(name = "内部事件发布（D13 outbox）")
public class InternalEventController {

    @Autowired
    private IEventOutboxService eventOutboxService;

    /**
     * 发布领域事件：先落待发箱，再立即尝试投递一次
     */
    @Operation(summary = "发布领域事件（落待发箱后投递）")
    @PostMapping("publish")
    public Result publish(@RequestBody EventPublishCmd cmd) {
        try {
            boolean sent = eventOutboxService.publish(cmd);
            return sent ? Result.ok() : Result.ok("已接收，等待补偿投递");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /**
     * 人工重发：把失败件重置为待发并立即尝试一次
     */
    @Operation(summary = "人工重发失败事件")
    @PostMapping("retry/{id}")
    public Result retry(@PathVariable("id") Long id) {
        try {
            boolean sent = eventOutboxService.resend(id);
            return sent ? Result.ok() : Result.ok("已重试，仍未送达（继续等待补偿）");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /**
     * 失败件查询：供运维/管理端定位未送达事件
     */
    @Operation(summary = "查询发送失败的事件")
    @GetMapping("failed")
    public Result failed() {
        return Result.ok().put("data", eventOutboxService.listFailed());
    }
}