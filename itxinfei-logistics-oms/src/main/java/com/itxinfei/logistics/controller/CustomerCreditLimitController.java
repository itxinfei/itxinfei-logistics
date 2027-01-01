package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CustomerCreditLimit;
import com.itxinfei.logistics.service.ICustomerCreditLimitService;
import com.itxinfei.logistics.service.ICustomerCreditLimitService.CustomerCreditLimitSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户授信额度（C1 / R1 支付闸门配套）。
 *
 * <p>口径：已用额度 = oms_freight_bill 中 status∈{0待确认,1已确认,4争议中} 且未删除的
 * total_amount 合计，实时汇总不落库；未配置额度的客户视为不限额。</p>
 *
 * <p>对外：管理端 CRUD 由 web-manager 薄转发聚合；调度侧经
 * {@code /customer-credit-limit/internal/summary} 批量取汇总（Same-Token 保护，不经网关）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-19
 */
@Slf4j
@RestController
@RequestMapping("customer-credit-limit")
@Tag(name = "客户授信额度")
public class CustomerCreditLimitController {

    @Autowired
    private ICustomerCreditLimitService creditLimitService;

    /** 当前操作人（取不到返回 null） */
    private Long currentOperatorId() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    /**
     * 额度分页（含每条已用额度）。
     */
    @Operation(summary = "客户授信额度列表")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "clientId", required = false) String clientId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        IPage<CustomerCreditLimit> result = creditLimitService.page(page, pageSize, clientId);

        List<String> clientIds = new ArrayList<>();
        for (CustomerCreditLimit item : result.getRecords()) {
            clientIds.add(item.getClientId());
        }
        Map<String, BigDecimal> usedMap = new HashMap<>();
        if (!clientIds.isEmpty()) {
            for (Map.Entry<String, CustomerCreditLimitSummary> e
                    : creditLimitService.summarize(clientIds).entrySet()) {
                usedMap.put(e.getKey(), e.getValue().usedAmount());
            }
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (CustomerCreditLimit limit : result.getRecords()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", IdConverter.toStr(limit.getId()));
            item.put("clientId", limit.getClientId());
            item.put("creditAmount", limit.getCreditAmount());
            item.put("termDays", limit.getTermDays());
            item.put("status", limit.getStatus());
            item.put("remark", limit.getRemark());
            item.put("usedAmount", usedMap.getOrDefault(limit.getClientId(), BigDecimal.ZERO));
            item.put("createTime", limit.getCreateTime() == null ? null : limit.getCreateTime().toString());
            item.put("updateTime", limit.getUpdateTime() == null ? null : limit.getUpdateTime().toString());
            items.add(item);
        }

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("items", items);
        vo.put("counts", result.getTotal());
        vo.put("page", page == null ? 1 : page);
        vo.put("pagesize", pageSize == null ? 10 : pageSize);
        vo.put("pages", result.getPages());
        return Result.ok(vo);
    }

    /**
     * 单客户额度汇总（管理端详情/编辑回显）。
     */
    @Operation(summary = "单客户额度汇总")
    @GetMapping("/summary")
    public Result summary(@RequestParam("clientId") String clientId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        return Result.ok().put("data", toVo(creditLimitService.summarize(clientId)));
    }

    /**
     * 新增额度配置（同租户同客户唯一）。
     */
    @Operation(summary = "新增客户授信额度")
    @PostMapping("/save")
    public Result save(@RequestBody CustomerCreditLimit limit) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = creditLimitService.save(limit, currentOperatorId());
            return ok ? Result.ok() : Result.error(400, "保存失败");
        } catch (XfException e) {
            log.warn("新增授信额度被拒 clientId={}, msg={}", limit == null ? null : limit.getClientId(), e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("新增授信额度失败", e);
            return Result.error(500, "新增授信额度失败");
        }
    }

    /**
     * 修改额度配置（不含状态，状态走 /status）。
     */
    @Operation(summary = "修改客户授信额度")
    @PostMapping("/update")
    public Result update(@RequestBody CustomerCreditLimit limit) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = creditLimitService.update(limit, currentOperatorId());
            return ok ? Result.ok() : Result.error(400, "修改失败：配置不存在");
        } catch (XfException e) {
            log.warn("修改授信额度被拒 id={}, msg={}", limit == null ? null : limit.getId(), e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("修改授信额度失败", e);
            return Result.error(500, "修改授信额度失败");
        }
    }

    /**
     * 启用/冻结（1正常 0冻结）。
     */
    @Operation(summary = "启用或冻结授信额度")
    @PostMapping("/status")
    public Result changeStatus(@RequestParam("id") Long id,
                               @RequestParam("status") Integer status) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = creditLimitService.changeStatus(id, status, currentOperatorId());
            return ok ? Result.ok() : Result.error(400, "操作失败：配置不存在");
        } catch (XfException e) {
            log.warn("变更授信额度状态被拒 id={}, msg={}", id, e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("变更授信额度状态失败 id={}", id, e);
            return Result.error(500, "变更授信额度状态失败");
        }
    }

    /**
     * 删除额度配置（逻辑删除）。
     */
    @Operation(summary = "删除客户授信额度")
    @PostMapping("/delete")
    public Result remove(@RequestParam("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = creditLimitService.remove(id, currentOperatorId());
            return ok ? Result.ok() : Result.error(400, "删除失败：配置不存在");
        } catch (XfException e) {
            log.warn("删除授信额度被拒 id={}, msg={}", id, e.getMessage());
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("删除授信额度失败 id={}", id, e);
            return Result.error(500, "删除授信额度失败");
        }
    }

    /**
     * 批量汇总（内部，供 dispatch 候选过滤）：已用额度 + 是否超额判定所需字段。
     *
     * <p>入站凭证 Same-Token 由调用方 Feign 出站拦截器注入；tenantId 头透传自调度线程上下文。
     * 未配置额度的客户返回 N2 默认额度（{@code credit.default-amount}，缺省 5 万）与
     * {@code configured=false}；调度侧据此按默认额度判定超额。</p>
     */
    @Operation(summary = "批量额度汇总（内部）")
    @GetMapping("/internal/summary")
    public Result internalSummary(@RequestParam(value = "clientIds", required = false) String clientIds) {
        if (StringUtils.isBlank(clientIds)) {
            return Result.ok().put("data", List.of());
        }
        List<String> ids = new ArrayList<>();
        for (String id : clientIds.split(",")) {
            if (StringUtils.isNotBlank(id)) {
                ids.add(id.trim());
            }
        }
        List<Map<String, Object>> data = new ArrayList<>();
        for (Map.Entry<String, CustomerCreditLimitSummary> e : creditLimitService.summarize(ids).entrySet()) {
            data.add(toVo(e.getValue()));
        }
        return Result.ok().put("data", data);
    }

    private Map<String, Object> toVo(CustomerCreditLimitSummary summary) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("clientId", summary.clientId());
        vo.put("creditAmount", summary.creditAmount());
        vo.put("usedAmount", summary.usedAmount());
        vo.put("configured", summary.configured());
        return vo;
    }
}
