package com.itxinfei.logistics.service;

import com.itxinfei.logistics.entity.OmsShareLink;

import java.util.List;
import java.util.Map;

/**
 * 运单只读分享链接（《79》卡 H-5 / FR-109）
 *
 * <p>权限模型：<b>创建与撤销需要登录</b>（运营/客服在管理端操作，客户在 H5 操作），
 * <b>打开分享页不需要登录</b>，只凭 token。分享视图固定脱敏，不随调用者变化——
 * 少一个分支就少一处越权口子。</p>
 */
public interface IShareLinkService {

    /**
     * 为订单生成分享链接（同订单重复生成会复用未过期的有效链接，避免一人一链刷表）。
     *
     * @param orderId    订单ID（当前租户内）
     * @param expireHours 有效期小时数，null 取配置项默认值
     * @param maxViews   最大查看次数，null = 不限
     * @param operatorId 操作人（登录用户或会员 ID，仅留痕）
     * @return 链接信息（含 token、expireTime、是否复用）
     */
    Map<String, Object> createLink(Long orderId, Integer expireHours, Integer maxViews, Long operatorId);

    /**
     * 撤销链接：置 status=0，立刻不可访问（保留记录供审计）
     */
    void revoke(Long id);

    /**
     * 查某订单的分享链接列表（管理端/客户 H5 查看与撤销）
     */
    List<OmsShareLink> listByOrder(Long orderId);

    /**
     * 打开分享页的脱敏只读视图（免登录）。
     *
     * @param token 分享令牌
     * @return 脱敏视图；token 无效/过期/已撤销/超次数时抛业务异常（含明确原因）
     */
    Map<String, Object> viewByToken(String token);
}
