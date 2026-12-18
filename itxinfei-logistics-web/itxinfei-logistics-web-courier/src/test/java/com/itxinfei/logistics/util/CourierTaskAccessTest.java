package com.itxinfei.logistics.util;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mockStatic;

/**
 * {@link CourierTaskAccess} 归属校验单测（C4 Step 2.3）：本人放行、他人/无归属人拒绝、订单维度入口的 fail-open。
 */
@ExtendWith(MockitoExtension.class)
class CourierTaskAccessTest {

    @Mock
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;

    @InjectMocks
    private CourierTaskAccess courierTaskAccess;

    @Test
    void checkOwner_sameUser_passes() {
        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            assertThatCode(() -> courierTaskAccess.checkOwner(9001L, false)).doesNotThrowAnyException();
        }
    }

    @Test
    void checkOwner_otherUser_throws403WithOpMsg() {
        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            assertThatThrownBy(() -> courierTaskAccess.checkOwner(8002L, false))
                    .isInstanceOf(XfException.class)
                    .satisfies(e -> {
                        assertThat(((XfException) e).getCode()).isEqualTo(403);
                        assertThat(((XfException) e).getMsg()).isEqualTo(CourierTaskAccess.OP_DENY);
                    });
        }
    }

    @Test
    void checkOwner_viewAction_usesViewMsg() {
        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            assertThatThrownBy(() -> courierTaskAccess.checkOwner(8002L, true))
                    .isInstanceOf(XfException.class)
                    .satisfies(e -> assertThat(((XfException) e).getMsg()).isEqualTo(CourierTaskAccess.VIEW_DENY));
        }
    }

    @Test
    void checkOwner_nullOwner_throws403() {
        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            assertThatThrownBy(() -> courierTaskAccess.checkOwner(null, false))
                    .isInstanceOf(XfException.class)
                    .satisfies(e -> assertThat(((XfException) e).getCode()).isEqualTo(403));
        }
    }

    @Test
    void checkOwnerByOrder_taskOwnedByOther_throws403() {
        TaskPickupDispatchDTO task = new TaskPickupDispatchDTO();
        task.setCourierId(8002L);
        given(pickupDispatchTaskFeign.findByOrderId(100L, 1)).willReturn(task);

        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            assertThatThrownBy(() -> courierTaskAccess.checkOwnerByOrder("100", 1, false))
                    .isInstanceOf(XfException.class)
                    .satisfies(e -> assertThat(((XfException) e).getCode()).isEqualTo(403));
        }
    }

    @Test
    void checkOwnerByOrder_noTask_passes() {
        given(pickupDispatchTaskFeign.findByOrderId(100L, 1)).willReturn(null);

        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            // 未分配任务的试算场景放行（fail-open）
            assertThatCode(() -> courierTaskAccess.checkOwnerByOrder("100", 1, false)).doesNotThrowAnyException();
        }
    }

    @Test
    void checkOwnerByOrder_invalidOrderId_passes() {
        try (MockedStatic<RequestContext> ctx = mockStatic(RequestContext.class)) {
            ctx.when(RequestContext::getUserId).thenReturn("9001");

            // 非数字订单号交由下游报「订单不存在」，此处不拦截
            assertThatCode(() -> courierTaskAccess.checkOwnerByOrder("not-a-number", 1, false))
                    .doesNotThrowAnyException();
        }
    }
}
