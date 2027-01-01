/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递管理内部端点（收件登记/分拣路由/发运交接）
 */
package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.EmsBatchIntakeDTO;
import com.itxinfei.logistics.DTO.EmsRuleDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.EmsHandoverRecord;
import com.itxinfei.logistics.entity.EmsIntakeRecord;
import com.itxinfei.logistics.entity.EmsSortResult;
import com.itxinfei.logistics.entity.EmsSortRule;
import com.itxinfei.logistics.service.IEmsService;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * EMS 快递管理内部端点（EMS-01~03）。
 *
 * <p>网关无 oms 内部路由，由 itxinfei-logistics-web-manager 聚合层暴露给管理端；
 * 派件流转复用既有 DIS 取派件链路，本控制器只负责收件/分拣/交接。</p>
 */
@RestController
@RequestMapping("ems")
@RequiredArgsConstructor
@Tag(name = "EMS快递管理")
public class EmsController {

    private final IEmsService emsService;

    /** EMS-01 批量收件登记（收件即建运单） */
    @Operation(summary = "批量收件登记")
    @PostMapping("/intake/batch")
    public Result batchIntake(@RequestBody EmsBatchIntakeDTO dto) {
        List<EmsIntakeRecord> records = emsService.batchIntake(dto);
        Map<String, Object> data = new HashMap<>();
        data.put("records", records);
        data.put("count", records.size());
        return Result.ok().put("data", data);
    }

    /** EMS-01 收件清单分页 */
    @Operation(summary = "收件清单分页")
    @GetMapping("/intake/page")
    public Result intakePage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                             @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                             @RequestParam(value = "waybillNo", required = false) String waybillNo,
                             @RequestParam(value = "sortStatus", required = false) Integer sortStatus) {
        Page<EmsIntakeRecord> result = emsService.intakePage(page, pageSize, waybillNo, sortStatus);
        return wrapPage(result);
    }

    /** EMS-02 路由规则分页 */
    @Operation(summary = "路由规则分页")
    @GetMapping("/rules/page")
    public Result rulePage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                          @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                          @RequestParam(value = "ruleName", required = false) String ruleName,
                          @RequestParam(value = "status", required = false) Integer status) {
        Page<EmsSortRule> result = emsService.rulePage(page, pageSize, ruleName, status);
        return wrapPage(result);
    }

    /** EMS-02 新增/修改路由规则 */
    @Operation(summary = "保存路由规则")
    @PostMapping("/rules")
    public Result saveRule(@RequestBody EmsRuleDTO dto) {
        return Result.ok().put("data", emsService.saveRule(dto));
    }

    /** EMS-02 启停路由规则 */
    @Operation(summary = "启停路由规则")
    @PostMapping("/rules/{id}/status")
    public Result toggleRuleStatus(@PathVariable("id") Long id,
                                  @RequestParam("status") Integer status) {
        return Result.ok().put("data", emsService.toggleRuleStatus(id, status));
    }

    /** EMS-02 执行分拣（按规则生成装车清单，幂等） */
    @Operation(summary = "执行分拣")
    @PostMapping("/sort")
    public Result sortAll() {
        return Result.ok().put("data", emsService.sortAll());
    }

    /** EMS-02 装车清单分页 */
    @Operation(summary = "装车清单分页")
    @GetMapping("/sort-results/page")
    public Result sortResultPage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                                 @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                 @RequestParam(value = "lineId", required = false) Long lineId) {
        Page<EmsSortResult> result = emsService.sortResultPage(page, pageSize, lineId);
        return wrapPage(result);
    }

    /** EMS-03 发运交接（按线路汇总留痕） */
    @Operation(summary = "发运交接")
    @PostMapping("/handover")
    public Result handover(@RequestParam("lineId") Long lineId,
                          @RequestParam("fromStationId") Long fromStationId,
                          @RequestParam("toStationId") Long toStationId,
                          @RequestParam(value = "handoverBy", required = false) Long handoverBy,
                          @RequestParam(value = "remark", required = false) String remark) {
        return Result.ok().put("data", emsService.handover(lineId, fromStationId, toStationId, handoverBy, remark));
    }

    /** EMS-03 交接记录分页（交接留痕查询） */
    @Operation(summary = "交接记录分页")
    @GetMapping("/handover/page")
    public Result handoverPage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                               @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                               @RequestParam(value = "lineId", required = false) Long lineId) {
        return wrapPage(emsService.handoverPage(page, pageSize, lineId));
    }

    /** 统一分页包装（items/total/pages/page/pageSize，管理端分页结构） */
    private Result wrapPage(Page<?> page) {
        Map<String, Object> data = new HashMap<>();
        data.put("items", page.getRecords());
        data.put("total", page.getTotal());
        data.put("pages", page.getPages());
        data.put("page", page.getCurrent());
        data.put("pageSize", page.getSize());
        return Result.ok().put("data", data);
    }
}
