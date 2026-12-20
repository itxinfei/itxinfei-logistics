package com.itxinfei.logistics.common.context;

import java.util.List;

/**
 * FEAT-022 组织行级隔离：解析操作人的「可见机构集合」（主机构 + 全部下级机构）。
 *
 * <p>由 auth 侧 {@code GET /internal/org/scope-org-ids?userId=} 计算并缓存，各业务服务通过
 * {@code OrgFeign} 调用。实现方必须保证幂等、可降级。</p>
 *
 * <p><b>返回值三态约定（重要）</b>：
 * <ul>
 *   <li>非空列表 —— 正常范围，SQL 追加 {@code (col IS NULL OR col IN (...))}；</li>
 *   <li>空列表 —— 该用户确实没有可用数据范围（未挂机构/机构被删），SQL 过滤为恒假；</li>
 *   <li>{@code null} —— <b>无法判定</b>（鉴权服务不可用、调用异常等），调用方按「不加条件」放行并告警，
 *       即 fail-open，绝不允许自行用主机构推导放大范围。</li>
 * </ul>
 */
@FunctionalInterface
public interface OrgScopeResolver {

    /**
     * 解析可见机构集合。
     *
     * @param userId 操作人ID（sys_user.id）
     * @return 可见机构ID列表；空列表＝无数据范围；null＝无法判定（放行并告警）
     */
    List<Long> resolve(Long userId);
}
