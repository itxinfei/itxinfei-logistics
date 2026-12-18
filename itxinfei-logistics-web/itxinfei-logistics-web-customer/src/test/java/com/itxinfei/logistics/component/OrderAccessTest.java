package com.itxinfei.logistics.component;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.feign.OrderFeign;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * {@link OrderAccess} 归属校验单测（C4 Step 2.2）：本人放行、他人拒绝、订单不存在/无归属人从严拒绝。
 */
@ExtendWith(MockitoExtension.class)
class OrderAccessTest {

    @Mock
    private MemberIdentityResolver memberIdentityResolver;

    @Mock
    private OrderFeign orderFeign;

    @InjectMocks
    private OrderAccess orderAccess;

    @Test
    void requireOwned_sameMember_returnsOrder() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        OrderDTO order = new OrderDTO();
        order.setId("100");
        order.setMemberId("9001");
        given(orderFeign.findById("100")).willReturn(order);

        assertThat(orderAccess.requireOwned("100")).isSameAs(order);
    }

    @Test
    void requireOwned_otherMember_throws403() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        OrderDTO order = new OrderDTO();
        order.setId("100");
        order.setMemberId("8002");
        given(orderFeign.findById("100")).willReturn(order);

        assertThatThrownBy(() -> orderAccess.requireOwned("100"))
                .isInstanceOf(OrderAccessException.class)
                .satisfies(e -> assertThat(((OrderAccessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void requireOwned_missingOrder_throws400() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        given(orderFeign.findById("100")).willReturn(null);

        assertThatThrownBy(() -> orderAccess.requireOwned("100"))
                .isInstanceOf(OrderAccessException.class)
                .satisfies(e -> assertThat(((OrderAccessException) e).getCode()).isEqualTo(400));
    }

    @Test
    void requireOwned_orderWithoutOwner_throws403() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        OrderDTO order = new OrderDTO();
        order.setId("100");
        order.setMemberId(null);
        given(orderFeign.findById("100")).willReturn(order);

        assertThatThrownBy(() -> orderAccess.requireOwned("100"))
                .isInstanceOf(OrderAccessException.class)
                .satisfies(e -> assertThat(((OrderAccessException) e).getCode()).isEqualTo(403));
    }
}
