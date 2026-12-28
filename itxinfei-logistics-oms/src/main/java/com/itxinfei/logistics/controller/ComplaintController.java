package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintQueryDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import com.itxinfei.logistics.service.IComplaintService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 客服工单内部接口 —— C19（发起 → 受理 → 处理 → 关闭，破损转理赔）。
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/complaint/*} 暴露（见 ComplaintFeign）。状态流转一律走
 * {@code StateTransitionValidator#validateComplaintTransition}。</p>
 */
@Slf4j
@RestController
@RequestMapping("complaint")
@Tag(name = "客服工单(C19)")
public class ComplaintController {

    @Autowired
    private IComplaintService complaintService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "发起工单")
    @PostMapping("")
    public Result create(@RequestBody ComplaintCreateDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            OmsComplaintOrder entity = complaintService.create(dto, currentOperator());
            return Result.ok().put("data", entity);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("[客服工单] 发起失败: orderId={}", dto == null ? null : dto.getOrderId(), e);
            return Result.error(500, "发起失败，请稍后重试");
        }
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "source", required = false) Integer source,
                       @RequestParam(value = "type", required = false) String type,
                       @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                       @RequestParam(value = "overdue", required = false) Boolean overdue,
                       @RequestParam(value = "createBy", required = false) String createBy,
                       @RequestParam(value = "complaintScene", required = false) String complaintScene,
                       @RequestParam(value = "escalationLevel", required = false) Integer escalationLevel) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        ComplaintQueryDTO query = new ComplaintQueryDTO();
        query.setOrderId(orderId);
        query.setStatus(status);
        query.setSource(source);
        query.setType(type);
        query.setResponsibleParty(responsibleParty);
        query.setOverdue(overdue);
        query.setComplaintScene(complaintScene);
        query.setEscalationLevel(escalationLevel);
        if (StringUtils.isNotBlank(createBy)) {
            query.setCreateBy(IdConverter.toLong(createBy));
        }
        return Result.ok().put("data", complaintService.page(query, page, pageSize));
    }

    @Operation(summary = "详情")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.detail(id));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "受理（当前登录人为受理人）")
    @PutMapping("/{id}/accept")
    public Result accept(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.accept(id, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "定责（已受理 → 已定责）")
    @PutMapping("/{id}/fault")
    public Result fault(@PathVariable("id") Long id, @RequestBody ComplaintProcessDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.fault(id, dto, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "处理（兼容旧端点，委托定责）")
    @PutMapping("/{id}/process")
    public Result process(@PathVariable("id") Long id, @RequestBody ComplaintProcessDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.process(id, dto, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "赔付登记（已定责 → 已赔付）")
    @PutMapping("/{id}/compensate")
    public Result compensate(@PathVariable("id") Long id, @RequestBody ComplaintCompensateDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.compensate(id, dto, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "关闭（已定责/已赔付 → 已关闭）")
    @PutMapping("/{id}/close")
    public Result close(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.close(id, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "驳回（已提交/已受理 → 已驳回）")
    @PutMapping("/{id}/reject")
    public Result reject(@PathVariable("id") Long id, @RequestBody ComplaintRejectDTO dto) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.reject(id, dto, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "取消（兼容旧端点，委托驳回）")
    @PutMapping("/{id}/cancel")
    public Result cancel(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = complaintService.cancel(id, currentOperator());
            return ok ? Result.ok() : Result.error(400, "取消失败：记录不存在");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "破损转理赔（复用 EXC-01，回填 claimId）")
    @PostMapping("/{id}/to-claim")
    public Result toClaim(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", complaintService.toClaim(id, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "按月取已关闭工单的司机投诉数（内部端点：work KPI 回写用）")
    @GetMapping("/count-by-driver")
    public Result countByDriver(@RequestParam("month") String month) {
        try {
            List<Map<String, Object>> data = complaintService.countClosedByDriverInMonth(month);
            return Result.ok().put("data", data);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "统计报表（闭环率/处理时长P50·P95/责任方分布/月度趋势/超期未处理；《86》§SPEC-5.1，Q-X64）")
    @GetMapping("/stats")
    public Result stats(@RequestParam(value = "fromMonth", required = false) String fromMonth,
                        @RequestParam(value = "toMonth", required = false) String toMonth) {
        try {
            return Result.ok().put("data", complaintService.stats(fromMonth, toMonth));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}
