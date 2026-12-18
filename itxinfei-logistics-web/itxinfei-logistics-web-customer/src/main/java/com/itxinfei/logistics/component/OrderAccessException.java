package com.itxinfei.logistics.component;

/**
 * 订单归属校验失败异常：客户 BFF 的订单访问未通过「资源归属」校验——
 * 订单不存在（400）或订单不属于当前登录会员（403）。
 *
 * <p>由 {@code MemberIdentityExceptionHandler} 统一转 Result，业务调用点直接抛出即可，
 * 与 {@link MemberIdentityException} 同一出口，不再每个 Controller 重复判空比对。</p>
 */
public class OrderAccessException extends RuntimeException {

    /** 400 订单不存在；403 非本人订单 */
    private final int code;

    public OrderAccessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
