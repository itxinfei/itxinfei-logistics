package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OfflinePaymentRecord;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.SettlementOrderMapper;
import com.itxinfei.logistics.service.IOfflinePaymentService;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 对公转账到账登记与核销内部数据服务（C18-POD-09，《133》AC-3）。
 *
 * <p>网关无 /api/oms 路由，对外由 web-manager BFF 经 Feign 聚合暴露
 * （{@code /api/manager/finance/offline-payment/**}）；写操作由 oms OperLogInterceptor 自动审计。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Slf4j
@RestController
@RequestMapping("offline-payment")
@Tag(name = "对公到账登记与核销")
public class OfflinePaymentController {

    @Autowired
    private IOfflinePaymentService offlinePaymentService;

    @Autowired
    private SettlementOrderMapper settlementOrderMapper;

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

    @Operation(summary = "录款（对公回单号幂等）")
    @PostMapping("/submit")
    public Result submit(@RequestBody(required = false) Map<String, Object> body) {
        if (body == null) {
            return Result.error(400, "请求体不能为空");
        }
        try {
            Object amount = body.get("amount");
            OfflinePaymentRecord saved = offlinePaymentService.submit(
                    str(body.get("receiptNo")),
                    str(body.get("payerName")),
                    amount == null || StringUtils.isBlank(amount.toString()) ? null : new BigDecimal(amount.toString()),
                    toLong(body.get("settlementOrderId")),
                    currentOperator(),
                    str(body.get("remark")));
            return Result.ok().put("data", saved);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        } catch (NumberFormatException e) {
            return Result.error(400, "金额或结算单ID格式非法");
        }
    }

    @Operation(summary = "可选应收结算单（未结算，供回单录款/关联下拉）")
    @GetMapping("/settlement-options")
    public Result settlementOptions() {
        List<SettlementOrder> list = settlementOrderMapper.selectList(new LambdaQueryWrapper<SettlementOrder>()
                .eq(SettlementOrder::getDirection, 1)
                .ne(SettlementOrder::getStatus, 2)
                .orderByDesc(SettlementOrder::getCreateTime)
                .last("limit 200"));
        return Result.ok().put("data", list);
    }

    @Operation(summary = "对公到账分页")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "settlementOrderId", required = false) Long settlementOrderId,
                       @RequestParam(value = "keyword", required = false) String keyword) {
        Page<OfflinePaymentRecord> p = offlinePaymentService.page(page, pageSize, status, settlementOrderId, keyword);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "关联结算单（仅待核销）")
    @PostMapping("/{id}/bind")
    public Result bind(@PathVariable("id") Long id,
                       @RequestBody(required = false) Map<String, Object> body) {
        try {
            OfflinePaymentRecord updated = offlinePaymentService.bindSettlement(
                    id, body == null ? null : toLong(body.get("settlementOrderId")), currentOperator());
            return Result.ok().put("data", updated);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "核销（PENDING → CONFIRMED，同事务累加结算单已结算金额）")
    @PostMapping("/{id}/confirm")
    public Result confirm(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        try {
            int rows = offlinePaymentService.confirm(id, currentOperator(),
                    body == null ? null : str(body.get("remark")));
            return Result.ok().put("data", rows);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "标记争议（原因必填，不计入核销金额）")
    @PostMapping("/{id}/dispute")
    public Result dispute(@PathVariable("id") Long id,
                          @RequestBody(required = false) Map<String, Object> body) {
        try {
            int rows = offlinePaymentService.dispute(id, currentOperator(),
                    body == null ? null : str(body.get("remark")));
            return Result.ok().put("data", rows);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    private String str(Object value) {
        return value == null ? null : StringUtils.trimToNull(value.toString());
    }
}
