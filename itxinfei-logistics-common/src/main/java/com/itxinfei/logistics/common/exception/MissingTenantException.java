package com.itxinfei.logistics.common.exception;

/**
 * 缺少租户上下文（C4 Step 3 租户严格校验）。
 *
 * <p>多租户单库下，{@code tenant_id} 是数据隔离的唯一依据：缺了它，SQL 要么回落 0（跨租户脏数据），
 * 要么查空。所以严格模式下解析不到租户不是「降级」，而是直接拒绝。</p>
 *
 * <p>沿用仓库统一口径：HTTP 200 + 业务 code=403（见 {@link XfException}），
 * 由 common 的 {@code GlobalExceptionHandler} 统一映射。</p>
 */
public class MissingTenantException extends XfException {

    /** 无权限/拒绝访问对应的错误码 */
    public static final int FORBIDDEN = 403;

    private static final String DEFAULT_MESSAGE = "缺少租户上下文，拒绝访问";

    public MissingTenantException() {
        super(DEFAULT_MESSAGE, FORBIDDEN);
    }

    public MissingTenantException(String message) {
        super(message, FORBIDDEN);
    }
}
