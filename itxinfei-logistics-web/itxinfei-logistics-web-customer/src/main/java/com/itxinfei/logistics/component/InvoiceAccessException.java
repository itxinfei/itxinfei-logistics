/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：客户发票归属校验失败异常（批 2.2）
 */
package com.itxinfei.logistics.component;

import lombok.Getter;

/**
 * 发票归属拒绝：400 发票不存在 / 403 非本人发票（口径对齐 {@link BillAccessException}，
 * 由 {@code MemberIdentityExceptionHandler} 统一转 Result）。
 */
@Getter
public class InvoiceAccessException extends RuntimeException {

    private final int code;

    public InvoiceAccessException(int code, String message) {
        super(message);
        this.code = code;
    }
}
