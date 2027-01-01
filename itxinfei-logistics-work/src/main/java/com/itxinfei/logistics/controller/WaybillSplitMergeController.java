package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.TransportSplitMergeLogDTO;
import com.itxinfei.logistics.DTO.WaybillMergeDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IWaybillSplitMergeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 运单拆合单（ORD-05）内部接口
 *
 * <p>数据所有权在 itxinfei-logistics-work（work_transport_order），订单联动校验走 OrderFeign。
 * 对外由 itxinfei-logistics-web-manager 聚合 {@code /api/manager/waybill-split-merge/*} 暴露。</p>
 */
@Slf4j
@RestController
@RequestMapping("waybill-split-merge")
@Tag(name = "运单拆合单(ORD-05)")
public class WaybillSplitMergeController {

    @Autowired
    private IWaybillSplitMergeService waybillSplitMergeService;

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "合单（多个待调度运单归入主单）")
    @PostMapping("/merge")
    public Result merge(@RequestBody WaybillMergeDTO mergeDTO) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (mergeDTO == null) {
            return Result.error(400, "合单入参不能为空");
        }
        try {
            waybillSplitMergeService.merge(mergeDTO.getMainId(), mergeDTO.getChildIds(), RequestContext.getUserName());
            return Result.ok();
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "拆单（解除合并组，全部还原 normal）")
    @PostMapping("/{mainId}/split")
    public Result split(@PathVariable("mainId") Long mainId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            waybillSplitMergeService.split(mainId, RequestContext.getUserName());
            return Result.ok();
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "拆合留痕分页（含操作人与原因，ORD-05）")
    @GetMapping("/log")
    public PageResponse<TransportSplitMergeLogDTO> pageLog(
            @RequestParam(name = "page", required = false, defaultValue = "1") Integer page,
            @RequestParam(name = "pageSize", required = false, defaultValue = "10") Integer pageSize) {
        return waybillSplitMergeService.pageLog(page, pageSize);
    }
}
