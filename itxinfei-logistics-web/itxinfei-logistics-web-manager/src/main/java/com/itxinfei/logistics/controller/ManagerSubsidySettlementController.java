package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.SubsidyRuleFeign;
import com.itxinfei.logistics.feign.SubsidySettlementFeign;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端补贴月结 —— 薄转发至 itxinfei-logistics-work，网关前缀 /api/manager/settlement/subsidy。
 *
 * <p>111《111》§SPEC-3.3（按件：单件金额 × 当月妥投件数）。权限码
 * {@code finance:subsidy:settlement:*} 具体码禁通配。结算单的网点名/规则名在 BFF 层补齐，
 * 避免前端为了两个名字再发两轮请求。</p>
 */
@Slf4j
@RestController
@RequestMapping("settlement/subsidy")
@RequiredArgsConstructor
@Tag(name = "补贴月结")
public class ManagerSubsidySettlementController {

    private final SubsidySettlementFeign subsidySettlementFeign;
    private final SubsidyRuleFeign subsidyRuleFeign;
    private final OrgFeign orgFeign;

    @Operation(summary = "月结计算/重算（month 缺省=上一自然月）")
    @PostMapping("/calculate")
    @SaCheckPermission("finance:subsidy:settlement:calculate")
    public Result calculate(@RequestParam(value = "month", required = false) String month) {
        return subsidySettlementFeign.calculate(month);
    }

    @Operation(summary = "结算单分页")
    @PostMapping("/page")
    @SaCheckPermission("finance:subsidy:settlement:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "settleNo", required = false) String settleNo,
                       @RequestParam(value = "orgId", required = false) Long orgId,
                       @RequestParam(value = "ruleId", required = false) Long ruleId,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "statMonth", required = false) String statMonth) {
        Result r = subsidySettlementFeign.page(page, pageSize, settleNo, orgId, ruleId, status, statMonth);
        enrichPage(r);
        return r;
    }

    @Operation(summary = "结算单详情（头+派件明细）")
    @GetMapping("/{id}")
    @SaCheckPermission("finance:subsidy:settlement:detail")
    public Result detail(@PathVariable("id") Long id) {
        Result r = subsidySettlementFeign.detail(id);
        if (r == null || !(r.get("data") instanceof Map)) {
            return r;
        }
        Map<String, Object> data = (Map<String, Object>) r.get("data");
        if (data.get("settlement") instanceof Map) {
            Map<String, Object> settlement = (Map<String, Object>) data.get("settlement");
            settlement.put("orgName", orgName(settlement.get("orgId")));
        }
        return r;
    }

    @Operation(summary = "审核（0→1）")
    @PostMapping("/{id}/approve")
    @SaCheckPermission("finance:subsidy:settlement:approve")
    public Result approve(@PathVariable("id") Long id,
                         @RequestParam(value = "auditRemark", required = false) String auditRemark) {
        return subsidySettlementFeign.approve(id, auditRemark);
    }

    // ---------- JSON 级名称装配 ----------

    /** page 结果：data 为 Page 序列化 Map，遍历 records 补 orgName + ruleName */
    @SuppressWarnings("unchecked")
    private void enrichPage(Result r) {
        if (r == null || !(r.get("data") instanceof Map)) {
            return;
        }
        Object records = ((Map<String, Object>) r.get("data")).get("records");
        if (!(records instanceof List)) {
            return;
        }
        Map<Long, String> orgNames = orgNameMap(collectIds((List<Object>) records, "orgId"));
        for (Object row : (List<Object>) records) {
            if (!(row instanceof Map)) {
                continue;
            }
            Map<String, Object> m = (Map<String, Object>) row;
            Long orgId = toLong(m.get("orgId"));
            m.put("orgName", orgId == null ? null : orgNames.getOrDefault(orgId, "网点#" + orgId));
            Long ruleId = toLong(m.get("ruleId"));
            m.put("ruleName", ruleId == null ? null : ruleName(ruleId));
        }
    }

    private List<Long> collectIds(List<Object> rows, String key) {
        List<Long> ids = new ArrayList<>();
        for (Object row : rows) {
            if (!(row instanceof Map)) {
                continue;
            }
            Long v = toLong(((Map<?, ?>) row).get(key));
            if (v != null && !ids.contains(v)) {
                ids.add(v);
            }
        }
        return ids;
    }

    private Map<Long, String> orgNameMap(List<Long> orgIds) {
        Map<Long, String> names = new HashMap<>();
        try {
            Map<Long, OrgDTO> map = ManagerBeanUtil.loadOrgsBatch(orgIds, orgFeign);
            map.forEach((id, dto) -> names.put(id, dto.getName()));
        } catch (Exception e) {
            log.warn("[补贴月结] 网点名批量查询失败: {}", e.getMessage());
        }
        return names;
    }

    private String orgName(Object orgIdObj) {
        Long orgId = toLong(orgIdObj);
        if (orgId == null) {
            return null;
        }
        return orgNameMap(List.of(orgId)).getOrDefault(orgId, "网点#" + orgId);
    }

    /** 规则量小，逐个查询成本可接受；调用方均为单条/分页场景 */
    private String ruleName(Long ruleId) {
        try {
            Result r = subsidyRuleFeign.detail(ruleId);
            if (r != null && r.get("data") instanceof Map) {
                Object name = ((Map<?, ?>) r.get("data")).get("name");
                if (name != null) {
                    return String.valueOf(name);
                }
            }
        } catch (Exception e) {
            log.warn("[补贴月结] 规则名查询失败: ruleId={}", ruleId);
        }
        return "规则#" + ruleId;
    }

    private Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
