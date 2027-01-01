package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CustomerCredit;
import com.itxinfei.logistics.service.ICustomerCreditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户价值报表（《79》卡 E ⑤ RPT-07）—— 归集、列表、单客户趋势。
 *
 * <p>这是只读报表 + 一次性归集动作，不改任何结算单；归集结果落 customer_credit 快照。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@RestController
@RequestMapping("customer-credit")
@Tag(name = "客户价值报表")
public class CustomerCreditController {

    @Autowired
    private ICustomerCreditService customerCreditService;

    /**
     * 重新归集客户价值（按统计区间覆盖式重算）。
     */
    @Operation(summary = "客户价值归集（覆盖式）")
    @PostMapping("/rebuild")
    public Result rebuild(
            @RequestParam(value = "startDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate startDate,
            @RequestParam(value = "endDate", required = false)
            @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate endDate) {
        Long operator = currentOperatorId();
        return Result.ok(customerCreditService.rebuild(startDate, endDate, operator));
    }

    /**
     * 客户价值分页（金额倒序）。
     */
    @Operation(summary = "客户价值列表")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "level", required = false) Integer level) {
        IPage<CustomerCredit> result = customerCreditService.page(page, pageSize, level);
        List<Map<String, Object>> items = new ArrayList<>();
        for (CustomerCredit credit : result.getRecords()) {
            Map<String, Object> item = new HashMap<>();
            item.put("id", IdConverter.toStr(credit.getId()));
            item.put("clientId", credit.getClientId());
            item.put("level", credit.getLevel());
            item.put("totalAmount", credit.getTotalAmount());
            item.put("orderCount", credit.getOrderCount());
            item.put("avgAmount", credit.getAvgAmount());
            item.put("statStart", credit.getStatStart() == null ? null : credit.getStatStart().toString());
            item.put("statEnd", credit.getStatEnd() == null ? null : credit.getStatEnd().toString());
            item.put("computeTime", credit.getComputeTime() == null ? null : credit.getComputeTime().toString());
            items.add(item);
        }

        Map<String, Object> vo = new HashMap<>();
        vo.put("items", items);
        vo.put("counts", result.getTotal());
        vo.put("page", page == null ? 1 : page);
        vo.put("pagesize", pageSize == null ? 10 : pageSize);
        vo.put("pages", result.getPages());
        vo.put("thresholds", customerCreditService.thresholds());
        return Result.ok(vo);
    }

    /**
     * 单客户按月趋势（最近 N 个月）。
     */
    @Operation(summary = "客户价值趋势（按月）")
    @GetMapping("/trend")
    public Result trend(@RequestParam("clientId") String clientId,
                        @RequestParam(value = "months", required = false) Integer months) {
        return Result.ok(customerCreditService.trend(clientId, months));
    }

    /** 当前操作人（取不到返回 null，报表不因缺身份而失败） */
    private Long currentOperatorId() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }
}
