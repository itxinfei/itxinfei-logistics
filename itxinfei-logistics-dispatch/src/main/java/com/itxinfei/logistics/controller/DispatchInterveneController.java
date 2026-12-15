package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.DispatchInterveneForm;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IDispatchInterveneService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 调度执行与人工干预 API（《79》卡 H-1）
 *
 * <p>网关前缀：{@code /api/dispatch-service/dispatch-intervene/**}；管理端经
 * {@code itxinfei-logistics-web-manager} 的 {@code /api/manager/dispatch-ops/**} 薄转发（带权限码）。
 * 与它配套的只读可视化接口是既有的 {@code /scheduleLog/page}、{@code /scheduleLog/{id}}、
 * {@code /scheduleExceptionOrder/page}，本控制器不重复提供。</p>
 *
 * <p>为什么 rerun 是 POST 而不是 PUT：它不是幂等资源替换，而是「新增一条干预留痕 + 触发一次执行」，
 * 语义上是创建动作（卡 G-3 保证重跑本身不会重复建单，但留痕会按次累加，这是合规期望的行为）。</p>
 */
@Slf4j
@RestController
@RequestMapping("/dispatch-intervene")
@Tag(name = "调度执行与人工干预")
public class DispatchInterveneController {

    @Autowired
    private IDispatchInterveneService dispatchInterveneService;

    @GetMapping("/reasons")
    @Operation(summary = "干预理由枚举（白名单）")
    public Result reasons() {
        return Result.ok().put("data", dispatchInterveneService.reasonOptions());
    }

    @PostMapping("/rerun")
    @Operation(summary = "人工干预并重跑该机构调度（先留痕后重跑）")
    public Result rerun(@RequestBody DispatchInterveneForm form) {
        return Result.ok().put("data", dispatchInterveneService.rerun(form));
    }

    @GetMapping("/records")
    @Operation(summary = "该机构调度干预留痕")
    public Result records(@Parameter(description = "机构ID") @RequestParam("orgId") Long orgId,
                          @Parameter(description = "条数上限 1~50，缺省 10")
                          @RequestParam(value = "limit", required = false) Integer limit) {
        return Result.ok().put("data", dispatchInterveneService.records(orgId, limit));
    }
}
