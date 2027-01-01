package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.StayLoadContextQuery;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IStayLoadContextService;
import com.itxinfei.logistics.service.impl.StayLoadContextServiceImpl;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 停留点内部端点（《93》§SPEC-3.6 / M7 第二批）。
 *
 * <p><b>调用方</b>：itxinfei-logistics-netty 的 GPS 消费者（单窗，实时定性）与
 * itxinfei-logistics-base 的停留点夜间回填 Job（按车聚合全天窗口）。</p>
 *
 * <p><b>为什么不放 TransportTaskController</b>：该控制器映射 {@code transport-task}，
 * 本端点是「按停留窗口反查任务」，属轨迹域对任务域的只读消费，独立成类更清晰。</p>
 *
 * <p>安全口径与 work 其他 {@code /internal/**} 一致：不注册到网关、内网可达，
 * 由 Same-Token 拦截器校验（T-SEC-04）；租户由请求体显式传入，不依赖登录态。</p>
 */
@Slf4j
@RestController
@RequestMapping("/internal/stay")
@Tag(name = "停留点内部端点（netty/base 专用）")
public class StayInternalController {

    private final IStayLoadContextService stayLoadContextService;

    public StayInternalController(IStayLoadContextService stayLoadContextService) {
        this.stayLoadContextService = stayLoadContextService;
    }

    /**
     * 批量取停留窗口的装/卸候选与网点覆盖标记。
     *
     * <p>返回 data 为数组，与入参 windows 顺序一一对应；每个元素含
     * {@code start/end/nearStation/candidates}。</p>
     */
    @Operation(summary = "批量取停留装卸货上下文（《93》M7 第二批内部端点）")
    @PostMapping("/load-context")
    public Result loadContext(@RequestBody(required = false) StayLoadContextQuery query) {
        String invalid = validate(query);
        if (invalid != null) {
            return Result.error(400, invalid);
        }
        try {
            return Result.ok().put("data", stayLoadContextService.loadContext(query));
        } catch (Exception e) {
            log.error("[停留上下文] 查询失败: tenantId={}, truckId={}",
                    query.tenantId(), query.truckId(), e);
            return Result.error(500, "查询停留上下文失败");
        }
    }

    /** 参数校验：返回错误文案；合法返回 null */
    private String validate(StayLoadContextQuery query) {
        if (query == null) {
            return "请求体不能为空";
        }
        if (query.tenantId() == null || query.tenantId() <= 0) {
            return "tenantId必须为正数";
        }
        if (query.truckId() == null || query.truckId() <= 0) {
            return "truckId必须为正数";
        }
        List<StayLoadContextQuery.Window> windows = query.windows();
        if (windows == null || windows.isEmpty()) {
            return "windows不能为空";
        }
        if (windows.size() > StayLoadContextServiceImpl.MAX_WINDOWS) {
            return "windows数量超过单次上限" + StayLoadContextServiceImpl.MAX_WINDOWS;
        }
        for (StayLoadContextQuery.Window window : windows) {
            LocalDateTime start = IStayLoadContextService.parseWindowTime(window.start());
            LocalDateTime end = IStayLoadContextService.parseWindowTime(window.end());
            if (start == null || end == null || !start.isBefore(end)) {
                return "窗口时间非法（须为 yyyy-MM-dd HH:mm:ss，且 start 早于 end）";
            }
        }
        return null;
    }
}
