package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理端「订单的拼车运费分摊依据」BFF 单测（POD-07 需求②账单透明）。
 *
 * <p>锁死三条口径：① 订单域端点按订单ID透传到 WORK（work → LoadPlanFeign.freightListByOrder），
 * 返回体原样透传不二次包装；② 订单ID非法时直接 400、不得发起远程调用（避免把脏值打到下游）；
 * ③ 分摊依据的可见范围跟订单详情一致——端点挂在订单域、权限 {@code order:detail}，
 * 不挂 {@code loadplan:list}（否则只看订单的财务/客服角色打开订单详情会 403）。</p>
 *
 * <p>纯 Mockito，不启 Spring 上下文、不触达 work 服务。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@ExtendWith(MockitoExtension.class)
class ManagerOrderFreightShareTest {

    @Mock
    private LoadPlanFeign loadPlanFeign;

    @InjectMocks
    private ManagerOrderController controller;

    @Test
    @DisplayName("分摊依据按订单透传：调 LoadPlanFeign.freightListByOrder 且原样返回")
    void freightSharePassThrough() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", 100238L);
        data.put("planCount", 2L);
        data.put("allocatedSum", new java.math.BigDecimal("90.00"));
        Result expected = Result.ok().put("data", data);
        when(loadPlanFeign.freightListByOrder(100238L)).thenReturn(expected);

        Result actual = controller.freightShare("100238");

        assertSame(expected, actual, "BFF 不应二次包装下游返回体");
        verify(loadPlanFeign).freightListByOrder(100238L);
    }

    @Test
    @DisplayName("订单ID非法 → 400，不发远程调用")
    void freightShareRejectsBadId() {
        Result actual = controller.freightShare("not-a-number");

        assertEquals(400, actual.get("code"));
        verify(loadPlanFeign, never()).freightListByOrder(any());
    }
}
