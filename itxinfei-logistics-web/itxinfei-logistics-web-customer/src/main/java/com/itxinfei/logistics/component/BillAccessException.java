/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单访问异常（FEAT-014）
 */
package com.itxinfei.logistics.component;

/**
 * 对账单归属校验失败异常（C4 Step 2.5 / FEAT-014）——客户 BFF 的账单访问未通过「资源归属」校验：
 * 对账单不存在（400）或对账单不属于当前登录会员（403）。
 *
 * <p>口径与 {@link OrderAccessException} 同精神，只是资源换成账单：不静默放行、不回落。
 * 由 {@code MemberIdentityExceptionHandler} 统一转 Result，业务调用点直接抛出即可。</p>
 */
public class BillAccessException extends RuntimeException {

    /** 400 对账单不存在；403 非本人对账单 */
    private final int code;

    public BillAccessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
