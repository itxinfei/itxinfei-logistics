package com.itxinfei.logistics.component;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.feign.OrderFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单归属收口（C4 Step 2.2）：客户 BFF 所有「按 orderId 的读写」统一走这里。
 *
 * <p>判定口径：订单.member_id == 当前登录会员（member_info.id），二者不等、订单无归属人、
 * 订单不存在一律拒绝，不静默放行、不回落——与 {@code OwnershipAssert} 同精神，
 * 但把「查单 + 比对 + 提示语」收敛到唯一入口，避免各 Controller 散写导致漏改。</p>
 *
 * <p>使用方式：{@code OrderDTO order = orderAccess.requireOwned(id); }，
 * 拒绝时抛 {@link OrderAccessException}，由 BFF advice 统一转 Result。</p>
 */
@Slf4j
@Component
public class OrderAccess {

    /** 越权提示全站唯一口径 */
    private static final String DENY_MSG = "无权访问他人订单";

    private final MemberIdentityResolver memberIdentityResolver;
    private final OrderFeign orderFeign;

    public OrderAccess(MemberIdentityResolver memberIdentityResolver, OrderFeign orderFeign) {
        this.memberIdentityResolver = memberIdentityResolver;
        this.orderFeign = orderFeign;
    }

    /**
     * 取当前会员名下的订单（归属校验唯一入口）。
     *
     * @param orderId 订单 ID
     * @return 属于当前会员的订单
     * @throws OrderAccessException 订单不存在 → 400；非本人订单 → 403
     */
    public OrderDTO requireOwned(String orderId) {
        String memberId = memberIdentityResolver.requireCurrentMemberId();
        OrderDTO order = orderFeign.findById(orderId);
        if (order == null) {
            throw new OrderAccessException(400, "订单不存在");
        }
        // member_id 为 null 时 String.valueOf 得 "null"，不会等于真实 memberId，自然拒绝
        if (!memberId.equals(String.valueOf(order.getMemberId()))) {
            log.warn("[订单] 越权访问被拒绝: id={}, memberId={}, owner={}", orderId, memberId, order.getMemberId());
            throw new OrderAccessException(403, DENY_MSG);
        }
        return order;
    }
}
