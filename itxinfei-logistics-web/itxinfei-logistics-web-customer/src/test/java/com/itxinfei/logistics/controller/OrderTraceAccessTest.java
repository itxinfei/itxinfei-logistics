/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：客户订单轨迹归属抽测（FEAT-001）
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.component.OrderAccessException;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TraceFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@code OrderTraceController.trace} 归属抽测（FEAT-001 货主门户「实时轨迹」入口）。
 *
 * <p>这里刻意<b>不</b> mock {@link OrderAccess}，而是用真实组件 + mock 下游 Feign，
 * 验证「客户 A 传 B 的 orderId → 403，且运输任务/轨迹接口根本不会被调用」，
 * 把「按 id 接口必须先过归属收口」这条不变量钉在测试里。</p>
 */
@ExtendWith(MockitoExtension.class)
class OrderTraceAccessTest {

    private static final String ORDER_ID = "100";

    @Mock
    private MemberIdentityResolver memberIdentityResolver;

    @Mock
    private OrderFeign orderFeign;

    @Mock
    private TransportOrderFeign transportOrderFeign;

    @Mock
    private TransportTaskFeign transportTaskFeign;

    @Mock
    private TraceFeign traceFeign;

    @Mock
    private com.itxinfei.logistics.feign.kpi.OpsKpiDayFeign opsKpiDayFeign;

    @Mock
    private OrgFeign orgFeign;

    private OrderTraceController controller() {
        OrderAccess orderAccess = new OrderAccess(memberIdentityResolver, orderFeign);
        return new OrderTraceController(orderFeign, transportOrderFeign, transportTaskFeign,
                traceFeign, orderAccess, opsKpiDayFeign, orgFeign);
    }

    @Test
    void trace_otherMemberOrder_throws403_andSkipsDownstream() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        OrderDTO order = new OrderDTO();
        order.setId(ORDER_ID);
        order.setMemberId("8002");
        given(orderFeign.findById(ORDER_ID)).willReturn(order);

        assertThatThrownBy(() -> controller().trace(ORDER_ID))
                .isInstanceOf(OrderAccessException.class)
                .satisfies(e -> assertThat(((OrderAccessException) e).getCode()).isEqualTo(403));

        // 越权必须"早退"：不得继续查运单/任务/轨迹，避免泄露他人数据存在性
        verifyNoInteractions(transportOrderFeign, transportTaskFeign, traceFeign);
    }

    @Test
    void trace_missingOrder_throws400() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        given(orderFeign.findById(ORDER_ID)).willReturn(null);

        assertThatThrownBy(() -> controller().trace(ORDER_ID))
                .isInstanceOf(OrderAccessException.class)
                .satisfies(e -> assertThat(((OrderAccessException) e).getCode()).isEqualTo(400));
    }

    @Test
    void trace_ownOrderWithoutWaybill_returnsEmptyTracks() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        OrderDTO order = new OrderDTO();
        order.setId(ORDER_ID);
        order.setMemberId("9001");
        order.setStatus(10);
        given(orderFeign.findById(ORDER_ID)).willReturn(order);
        // 下单后、调度前无运单属正常，此时轨迹为空而不是报错
        given(transportOrderFeign.findByOrderId(100L)).willReturn(null);

        assertThat(controller().trace(ORDER_ID).get("data")).isNotNull();
        verifyNoInteractions(traceFeign);
    }
}
