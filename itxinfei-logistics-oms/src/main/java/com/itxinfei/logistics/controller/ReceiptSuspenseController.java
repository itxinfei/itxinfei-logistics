package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.ReceiptSuspense;
import com.itxinfei.logistics.service.IReceiptSuspenseService;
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

/**
 * 回单缺失挂账清单内部接口（FEAT-028）
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/receipt-suspense/*} 暴露（见 ReceiptSuspenseFeign）。</p>
 */
@Slf4j
@RestController
@RequestMapping("receipt-suspense")
@Tag(name = "回单挂账")
public class ReceiptSuspenseController {

    @Autowired
    private IReceiptSuspenseService receiptSuspenseService;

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

    @Operation(summary = "是否存在阻断结算的挂账")
    @GetMapping("/blocking")
    public Result blocking(@RequestParam("orderId") Long orderId) {
        return Result.ok().put("data", receiptSuspenseService.hasBlocking(orderId));
    }

    /**
     * 登记回单缺失挂账（幂等）。
     *
     * <p>允许系统态调用（MQ/事件线程可能没有用户头），operatorId 为空时按系统登记处理。</p>
     */
    @Operation(summary = "登记回单缺失挂账（幂等）")
    @PostMapping("/register")
    public Result register(@RequestBody ReceiptSuspense body) {
        try {
            ReceiptSuspense saved = receiptSuspenseService.register(
                    body == null ? null : body.getOrderId(),
                    body == null ? null : body.getTransportTaskId(),
                    body != null && body.getRegisterBy() != null ? body.getRegisterBy() : currentOperator(),
                    body == null ? null : StringUtils.trimToNull(body.getRemark()));
            return Result.ok().put("data", saved);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }

    @Operation(summary = "挂账分页（默认只看阻断中的待补传）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Long status,
                       @RequestParam(value = "orderId", required = false) Long orderId,
                       @RequestParam(value = "reason", required = false) String reason) {
        Page<ReceiptSuspense> p = receiptSuspenseService.page(page, pageSize, status, orderId, reason);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "处理挂账（已补传/已核销，解除结算阻断）")
    @PostMapping("/handle")
    public Result handle(@RequestBody ReceiptSuspense body) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            int rows = receiptSuspenseService.handle(
                    body == null ? null : body.getId(),
                    body == null ? null : body.getStatus(),
                    body == null ? null : StringUtils.trimToNull(body.getFileUrl()),
                    body == null ? null : StringUtils.trimToNull(body.getRemark()),
                    currentOperator());
            return Result.ok().put("data", rows);
        } catch (XfException e) {
            return Result.error(e.getCode(), e.getMessage());
        }
    }
}
