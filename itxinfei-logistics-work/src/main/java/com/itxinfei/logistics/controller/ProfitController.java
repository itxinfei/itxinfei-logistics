package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CostShareConfig;
import com.itxinfei.logistics.service.ICostAllocationService;
import com.itxinfei.logistics.service.IProfitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 利润查询内部接口 —— P0-6d / FIN-4（V1 只做毛利，不建利润表）
 *
 * <p>数据/服务层；对外由 itxinfei-logistics-web-manager 聚合 {@code /api/manager/profit/*}。
 * /profit/drill 钻取为 P1，本卡不做。C26（《96》§SPEC-4）新增 /allocation/** 与 /share-config。</p>
 */
@Slf4j
@RestController
@RequestMapping("profit")
@Tag(name = "利润核算")
public class ProfitController {

    @Autowired
    private IProfitService profitService;

    @Autowired
    private ICostAllocationService costAllocationService;

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "单趟利润")
    @GetMapping("/task/{taskId}")
    public Result taskProfit(@PathVariable("taskId") Long taskId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", profitService.taskProfit(taskId));
    }

    @Operation(summary = "单订单利润(C26 起优先读分摊结果)")
    @GetMapping("/order/{orderId}")
    public Result orderProfit(@PathVariable("orderId") Long orderId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", profitService.orderProfit(orderId));
    }

    @Operation(summary = "利润汇总(按月)")
    @GetMapping("/summary")
    public Result summary() {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<Map<String, Object>> data = profitService.summary();
        return Result.ok().put("data", data);
    }

    @Operation(summary = "利润排行(最赚/最亏)")
    @GetMapping("/ranking")
    public Result ranking() {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", profitService.ranking());
    }

    // ============================ C26 精细分摊 ============================

    @Operation(summary = "C26 按趟重算成本分摊")
    @PostMapping("/allocation/task/{taskId}")
    public Result allocateTask(@PathVariable("taskId") Long taskId,
                               @RequestBody(required = false) Map<String, Object> body) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        String strategy = (body == null || body.get("strategy") == null)
                ? null : String.valueOf(body.get("strategy"));
        return Result.ok().put("data",
                costAllocationService.allocateTask(taskId, strategy, currentUserId()));
    }

    @Operation(summary = "C26 查询趟分摊明细")
    @GetMapping("/allocation/task/{taskId}")
    public Result listTaskAllocation(@PathVariable("taskId") Long taskId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", costAllocationService.listByTask(taskId));
    }

    @Operation(summary = "C26 查询订单分摊明细")
    @GetMapping("/allocation/order/{orderId}")
    public Result listOrderAllocation(@PathVariable("orderId") Long orderId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", costAllocationService.listByOrder(orderId));
    }

    @Operation(summary = "C26 查询分摊策略/比例配置")
    @GetMapping("/share-config")
    public Result listShareConfig(@RequestParam(value = "taskId", required = false) Long taskId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        List<CostShareConfig> data = costAllocationService.listConfigs(taskId);
        return Result.ok().put("data", data);
    }

    @Operation(summary = "C26 保存分摊策略/比例配置")
    @PostMapping("/share-config")
    public Result saveShareConfig(@RequestBody(required = false) Map<String, Object> body) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        Long taskId = toLong(body.get("taskId"));
        String strategy = body.get("strategy") == null ? null : String.valueOf(body.get("strategy"));
        String remark = body.get("remark") == null ? null : String.valueOf(body.get("remark"));

        Map<Long, BigDecimal> ratios = new LinkedHashMap<>();
        Object items = body.get("items");
        if (items instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> map)) {
                    continue;
                }
                Long orderId = toLong(map.get("orderId"));
                Object ratioObj = map.get("shareRatio");
                if (orderId == null || ratioObj == null || String.valueOf(ratioObj).isBlank()) {
                    continue;
                }
                try {
                    ratios.put(orderId, new BigDecimal(String.valueOf(ratioObj).trim()));
                } catch (NumberFormatException ex) {
                    return Result.error(400, "比例格式非法：" + ratioObj);
                }
            }
        }
        return Result.ok().put("data",
                costAllocationService.saveConfig(taskId, strategy, ratios, remark, currentUserId()));
    }

    private Long currentUserId() {
        return toLong(RequestContext.getUserId());
    }

    private static Long toLong(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
