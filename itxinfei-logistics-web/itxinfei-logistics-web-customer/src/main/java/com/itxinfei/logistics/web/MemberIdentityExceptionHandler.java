package com.itxinfei.logistics.web;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.BillAccessException;
import com.itxinfei.logistics.component.InvoiceAccessException;
import com.itxinfei.logistics.component.MemberIdentityException;
import com.itxinfei.logistics.component.OrderAccessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 客户 BFF 异常处理：接管 {@link MemberIdentityException}（身份解析失败）与
 * {@link OrderAccessException}（订单归属校验失败），统一转 Result 响应。
 *
 * <p>其他异常维持各 Controller 既有 try/catch 行为，不在此扩大处理面（YAGNI）；
 * 未捕获的公共异常由 itxinfei-logistics-common 公共 advice 兜底，本类显式最高优先级压过它。</p>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class MemberIdentityExceptionHandler {

    /** 会员身份解析失败：按异常自带 code（400/401/403/500）回给前端 */
    @ExceptionHandler(MemberIdentityException.class)
    public Result handleMemberIdentity(MemberIdentityException e) {
        log.warn("[会员身份] 请求被拒绝: code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /** 订单归属校验失败：按异常自带 code（400 订单不存在 / 403 非本人订单）回给前端 */
    @ExceptionHandler(OrderAccessException.class)
    public Result handleOrderAccess(OrderAccessException e) {
        log.warn("[订单归属] 请求被拒绝: code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /** 对账单归属校验失败（C4 Step 2.5）：400 账单不存在 / 403 非本人账单 */
    @ExceptionHandler(BillAccessException.class)
    public Result handleBillAccess(BillAccessException e) {
        log.warn("[对账单归属] 请求被拒绝: code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /** 发票归属校验失败（批 2.2）：400 发票不存在 / 403 非本人发票 */
    @ExceptionHandler(InvoiceAccessException.class)
    public Result handleInvoiceAccess(InvoiceAccessException e) {
        log.warn("[发票归属] 请求被拒绝: code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }
}
