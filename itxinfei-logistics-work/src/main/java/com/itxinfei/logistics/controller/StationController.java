package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.HandoverConfirmDTO;
import com.itxinfei.logistics.DTO.ReceiptQueryDTO;
import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.DTO.StationCheckinDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.station.HandoverOrder;
import com.itxinfei.logistics.entity.station.StationCheckin;
import com.itxinfei.logistics.entity.station.WorkReceipt;
import com.itxinfei.logistics.service.station.IStationOpsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 场站作业内部接口（FEAT-027/028）
 *
 * <p>数据/服务层，网关无 /api/work 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/station/*}、司机端 BFF 聚合 {@code /api/driver/station/*} 暴露。
 * 回单状态查询同时供 web-courier 签收链经 Feign 调用（fail-open）。</p>
 */
@RestController
@RequestMapping("station")
@RequiredArgsConstructor
@Tag(name = "场站作业")
public class StationController {

    private final IStationOpsService stationOpsService;

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    // ==================== 到场签到 ====================

    @Operation(summary = "到场签到（按方案幂等）")
    @PostMapping("/checkin")
    public Result checkin(@RequestBody StationCheckinDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            StationCheckin checkin = stationOpsService.checkin(dto);
            return Result.ok().put("data", checkin);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "按方案查签到记录")
    @GetMapping("/checkin/{planId}")
    public Result findCheckin(@PathVariable("planId") Long planId) {
        return Result.ok().put("data", stationOpsService.findCheckinByPlan(planId));
    }

    // ==================== 交接单 ====================

    @Operation(summary = "创建交接单（按方案幂等）")
    @PostMapping("/handover-order")
    public Result createHandover(@RequestParam("planId") Long planId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            HandoverOrder order = stationOpsService.createHandover(planId);
            return Result.ok().put("data", order);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "交接确认（交方/接方各自签字）")
    @PostMapping("/handover-order/confirm")
    public Result confirmHandover(@RequestBody HandoverConfirmDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            HandoverOrder order = stationOpsService.confirm(dto);
            return Result.ok().put("data", order);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "按方案查交接单")
    @GetMapping("/handover-order/{planId}")
    public Result findHandover(@PathVariable("planId") Long planId) {
        return Result.ok().put("data", stationOpsService.findHandoverByPlan(planId));
    }

    @Operation(summary = "交接是否双方已确认（发车门禁用）")
    @GetMapping("/handover-order/confirmed")
    public Result handoverConfirmed(@RequestParam("planId") Long planId) {
        return Result.ok().put("data", stationOpsService.isHandoverConfirmed(planId));
    }

    // ==================== 回单 ====================

    @Operation(summary = "上传/补传回单（同任务+来源幂等更新）")
    @PostMapping("/receipt/upload")
    public Result uploadReceipt(@RequestBody ReceiptUploadDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            WorkReceipt receipt = stationOpsService.upload(dto);
            return Result.ok().put("data", receipt);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "回单归档")
    @PostMapping("/receipt/{id}/archive")
    public Result archiveReceipt(@PathVariable("id") Long id,
                                 @RequestParam(value = "operatorId", required = false) Long operatorId) {
        try {
            stationOpsService.archive(id, operatorId);
            return Result.ok();
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "回单核销")
    @PostMapping("/receipt/{id}/verify")
    public Result verifyReceipt(@PathVariable("id") Long id,
                                @RequestParam(value = "operatorId", required = false) Long operatorId) {
        try {
            stationOpsService.verify(id, operatorId);
            return Result.ok();
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "回单分页")
    @PostMapping("/receipt/page")
    public Result pageReceipt(@RequestBody(required = false) ReceiptQueryDTO query,
                              @RequestParam(value = "page", required = false) Integer page,
                              @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        Page<WorkReceipt> p = stationOpsService.page(query);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "按运输任务查回单列表")
    @GetMapping("/receipt/task/{taskTransportId}")
    public Result listByTask(@PathVariable("taskTransportId") Long taskTransportId) {
        return Result.ok().put("data", stationOpsService.listByTask(taskTransportId));
    }

    /**
     * 回单齐备状态（供 web-courier 签收链 fail-open 校验）。
     * 与页面端点不同：读接口允许无用户态，仅要求可信内网调用。
     */
    @Operation(summary = "运输任务回单是否齐备（state>=已传）")
    @GetMapping("/receipt/status")
    public Result receiptStatus(@RequestParam("taskId") Long taskId) {
        return Result.ok().put("data", stationOpsService.hasValidReceipt(taskId));
    }
}
