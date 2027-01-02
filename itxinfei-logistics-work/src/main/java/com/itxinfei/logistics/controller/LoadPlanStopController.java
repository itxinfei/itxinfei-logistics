package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.LoadPlanStopSaveDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.loadplan.ILoadPlanStopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 整车多点装卸接口（FTL-01）：配载方案停靠序列维护与现场打卡。
 *
 * <p>数据/服务层，与 {@link LoadPlanController} 同前缀，对外由 manager BFF
 * {@code /api/manager/load-plan/*} 与司机端 BFF 聚合暴露。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@RestController
@RequestMapping("load-plan/{planId}/stops")
@RequiredArgsConstructor
@Tag(name = "配载方案-多点装卸")
public class LoadPlanStopController {

    private final ILoadPlanStopService loadPlanStopService;

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "查停靠序列（含每点明细与完成度）")
    @GetMapping
    public Result list(@PathVariable("planId") Long planId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanStopService.list(planId));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    /**
     * 生成初始停靠序列（一装一卸，全部订单挂点）。
     *
     * <p>已有序列且未打卡时需显式 {@code overwrite=true} 才覆盖，避免误抹调度排好的多点顺序。</p>
     */
    @Operation(summary = "生成初始停靠序列（一装一卸）")
    @PostMapping("/generate")
    public Result generate(@PathVariable("planId") Long planId,
                           @RequestParam(value = "overwrite", required = false, defaultValue = "false") boolean overwrite) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanStopService.generate(planId, overwrite, currentUserId()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "全量保存停靠序列（重排+明细重建）")
    @PutMapping
    public Result save(@PathVariable("planId") Long planId, @RequestBody LoadPlanStopSaveDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanStopService.save(
                    planId, dto == null ? null : dto.getStops(), currentUserId()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "到达打卡")
    @PostMapping("/{stopId}/arrive")
    public Result arrive(@PathVariable("planId") Long planId, @PathVariable("stopId") Long stopId,
                         @RequestParam(value = "picture", required = false) String picture) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanStopService.arrive(planId, stopId, picture, currentUserId()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "完成打卡（按顺序执行，回写方案装载量）")
    @PostMapping("/{stopId}/complete")
    public Result complete(@PathVariable("planId") Long planId, @PathVariable("stopId") Long stopId,
                            @RequestParam(value = "picture", required = false) String picture) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanStopService.complete(planId, stopId, picture, currentUserId()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "跳过停靠点（须填原因）")
    @PostMapping("/{stopId}/skip")
    public Result skip(@PathVariable("planId") Long planId, @PathVariable("stopId") Long stopId,
                       @RequestParam(value = "reason", required = false) String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", loadPlanStopService.skip(planId, stopId, reason, currentUserId()));
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    private Long currentUserId() {
        String userId = RequestContext.getUserId();
        if (StringUtils.isBlank(userId)) {
            return null;
        }
        try {
            return Long.valueOf(userId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
