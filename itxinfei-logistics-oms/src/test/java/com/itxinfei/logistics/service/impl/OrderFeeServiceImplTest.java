package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OrderFee;
import com.itxinfei.logistics.mapper.OrderFeeMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C20 二期 PRORATE 部分签收核减单测（资金敏感，重点验证负额、幂等与"非少收不核减"守卫）。
 *
 * <p>纯 Mockito：count→baseMapper.selectCount、save→baseMapper.insert；orderMapper 查订单金额。</p>
 */
public class OrderFeeServiceImplTest {

    private static final long ORDER_ID = 915001L;

    private OrderFeeMapper feeMapper;
    private OrderMapper orderMapper;
    private OrderFeeServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OrderFee.class);
    }

    @BeforeEach
    public void setUp() {
        feeMapper = mock(OrderFeeMapper.class);
        orderMapper = mock(OrderMapper.class);
        service = new OrderFeeServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", feeMapper);
        ReflectionTestUtils.setField(service, "orderMapper", orderMapper);
    }

    private Order order(String amount) {
        Order o = new Order();
        o.setId(ORDER_ID);
        o.setAmount(amount == null ? null : new BigDecimal(amount));
        return o;
    }

    @Test
    @DisplayName("少收核减：全额100、实收3/计划5 → 落负 fee −40、feeCode=PARTIAL_REDUCTION、来源=自动")
    public void testDeductsNegativeAmount() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order("100.00"));
        when(feeMapper.selectCount(any())).thenReturn(0L); // 未核减过
        when(feeMapper.insert(any(OrderFee.class))).thenReturn(1);

        OrderFee fee = service.applyPartialReduction(ORDER_ID, 5, 3, 77L, "客服甲");

        assertNotNull(fee, "少收应生成核减明细");
        assertEquals(0, fee.getAmount().compareTo(new BigDecimal("-40.00")), "100×(1-3/5)=40 → 负额 -40");
        assertEquals("PARTIAL_REDUCTION", fee.getFeeCode());
        assertEquals(OrderFee.SOURCE_AUTO, fee.getSource());
        assertEquals("部分签收核减", fee.getFeeName());
        assertNotNull(fee.getCalcBasis());

        ArgumentCaptor<OrderFee> cap = ArgumentCaptor.forClass(OrderFee.class);
        verify(feeMapper).insert(cap.capture());
        assertEquals(0, cap.getValue().getAmount().compareTo(new BigDecimal("-40.00")));
    }

    @Test
    @DisplayName("幂等：同订单已存在 PARTIAL_REDUCTION → 不重复核减、不落库")
    public void testIdempotentSkip() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order("100.00"));
        when(feeMapper.selectCount(any())).thenReturn(1L); // 已核减

        OrderFee fee = service.applyPartialReduction(ORDER_ID, 5, 3, 77L, "客服甲");

        assertNull(fee, "已核减应幂等跳过");
        verify(feeMapper, never()).insert(any(OrderFee.class));
    }

    @Test
    @DisplayName("非少收：实收≥计划 → 不核减、不查金额")
    public void testNotPartialWhenRecvGePlan() {
        assertNull(service.applyPartialReduction(ORDER_ID, 5, 5, 77L, "客服甲"));
        assertNull(service.applyPartialReduction(ORDER_ID, 5, 6, 77L, "客服甲"));
        verify(orderMapper, never()).selectById(ORDER_ID);
        verify(feeMapper, never()).insert(any(OrderFee.class));
    }

    @Test
    @DisplayName("非法入参：计划≤0 或 实收≤0 → 不核减（安全侧）")
    public void testInvalidGuards() {
        assertNull(service.applyPartialReduction(ORDER_ID, 0, 3, 77L, "客服甲"));
        assertNull(service.applyPartialReduction(ORDER_ID, 5, 0, 77L, "客服甲"));
        assertNull(service.applyPartialReduction(null, 5, 3, 77L, "客服甲"));
        verify(feeMapper, never()).insert(any(OrderFee.class));
    }

    @Test
    @DisplayName("订单无有效运费金额 → 不核减")
    public void testNoOrderAmount() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order(null));
        assertNull(service.applyPartialReduction(ORDER_ID, 5, 3, 77L, "客服甲"));
        verify(feeMapper, never()).insert(any(OrderFee.class));
    }
}
