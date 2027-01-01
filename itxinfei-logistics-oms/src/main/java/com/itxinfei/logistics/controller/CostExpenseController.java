package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CostExpense;
import com.itxinfei.logistics.service.ICostExpenseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 成本票据采集与审核归集内部数据服务（C23，《133》AC-6）。
 *
 * <p>网关无 /api/oms 路由，对外由 web-manager BFF 经 Feign 聚合暴露
 * （{@code /api/manager/finance/cost-expense/**}）。审核通过后由 service 经
 * work 模块 CostFeign 回写 work_task_cost。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Slf4j
@RestController
@RequestMapping("cost-expense")
@Tag(name = "成本票据采集与审核归集")
public class CostExpenseController {

    @Autowired
    private ICostExpenseService costExpenseService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Long toLong(Object value) {
        if (value == null || StringUtils.isBlank(value.toString())) {
            return null;
        }
        return IdConverter.toLong(value.toString());
    }

    private String str(Object value) {
        return value == null ? null : StringUtils.trimToNull(value.toString());
    }

    @Operation(summary = "成本票据分页（状态/类型/归集态/车牌/关键字/费用时间区间）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) String status,
                       @RequestParam(value = "costType", required = false) String costType,
                       @RequestParam(value = "collectStatus", required = false) String collectStatus,
                       @RequestParam(value = "plateNo", required = false) String plateNo,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "beginTime", required = false) String beginTime,
                       @RequestParam(value = "endTime", required = false) String endTime) {
        try {
            Page<CostExpense> result = costExpenseService.page(page, pageSize, status, costType,
                    collectStatus, plateNo, keyword, beginTime, endTime);
            return Result.ok().put("data", result);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "手工登记票据（bill_no 幂等）")
    @PostMapping("/submit")
    public Result submit(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        try {
            return Result.ok().put("data", costExpenseService.submit(body, currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "Excel 行批量导入（BFF 解析 xlsx 后以 rows 数组转发）")
    @PostMapping("/import")
    public Result importRows(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        Object rowsObj = body.get("rows");
        if (!(rowsObj instanceof List<?> list)) {
            return Result.error(400, "rows 必须是数组");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) list;
        try {
            return Result.ok().put("data", costExpenseService.importRows(rows, currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "审核通过（PENDING→APPROVED，有趟次同事务回写趟成本）")
    @PostMapping("/{id:\\d+}/approve")
    public Result approve(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        try {
            String remark = body == null ? null : str(body.get("remark"));
            return Result.ok().put("data", costExpenseService.approve(id, currentOperator(), remark));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "审核驳回（原因必填，不计趟成本）")
    @PostMapping("/{id:\\d+}/reject")
    public Result reject(@PathVariable("id") Long id,
                         @RequestBody(required = false) Map<String, Object> body) {
        try {
            String remark = body == null ? null : str(body.get("remark"));
            int rows = costExpenseService.reject(id, currentOperator(), remark);
            return Result.ok().put("data", rows);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "待归集票据补关联趟次并回写趟成本")
    @PostMapping("/{id:\\d+}/link-task")
    public Result linkTask(@PathVariable("id") Long id,
                           @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? Map.of() : body;
        try {
            return Result.ok().put("data", costExpenseService.linkTask(
                    id,
                    toLong(b.get("taskTransportId")),
                    toLong(b.get("truckId")),
                    toLong(b.get("driverId")),
                    currentOperator()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }
}
