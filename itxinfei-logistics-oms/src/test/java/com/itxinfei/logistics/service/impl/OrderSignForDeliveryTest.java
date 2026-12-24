/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：妥投状态写入 signForDelivery 守卫测试（C2/SIG-006）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import com.itxinfei.logistics.service.SettlementService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 妥投状态写入（C2 / SIG-006）守卫测试。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li><b>不得静默成功</b>：订单停在非法中间态（非 7/8/9，如网点入库 4）时必须抛 409，
 *       不能因为 {@code updateById} 返回 false 被忽略而让上游误判签收成功——
 *       这是本轮修复的核心缺陷（三次写中订单那笔没落库，却被 work 补偿记成 SUCCESS）。</li>
 *   <li><b>幂等</b>：已到本次目标终态直接返回，不重复写库、不重复触发结算。</li>
 *   <li><b>终态不可逆</b>：已到对方终态或已取消时抛 409，交人工处理，不自动重试。</li>
 *   <li><b>前置流转</b>：7/8 先补「派送中(9)」再写终态；9 直写终态；每次写都是带旧状态值的条件写。</li>
 * </ol>
 *
 * <p>纯 Mockito：{@code selectById} 用连续桩模拟「第一次条件写后库中状态已推进」，
 * 与真实库的行为一致（updateById 内部每次都会重新读当前状态做流转校验）。</p>
 */
@DisplayName("妥投状态写入 signForDelivery")
public class OrderSignForDeliveryTest {

    private static final Long ORDER_ID = 1001L;
    private static final String ORDER_NO = "1001";

    private OrderMapper mapper;
    private SettlementService settlementService;
    private ISettlementOutboxService settlementOutboxService;
    private OrderServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        // MyBatis-Plus lambda 列缓存：无 Spring 容器时需手动初始化
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Order.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(OrderMapper.class);
        settlementService = mock(SettlementService.class);
        settlementOutboxService = mock(ISettlementOutboxService.class);
        // 默认结算成功，既有用例只关心「有没有触发结算」；失败登记待发箱另有专门用例
        when(settlementService.settle(any(), any())).thenReturn(true);
        service = new OrderServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "settlementService", settlementService);
        ReflectionTestUtils.setField(service, "settlementOutboxService", settlementOutboxService);
        // R2 业务指标埋点（批8）：signForDelivery 成功尾部会调 orderMetrics.recordDelivered，
        // 裸构造无 Spring 注入，需手动装一个真实 OrderMetrics（SimpleMeterRegistry 零依赖）
        ReflectionTestUtils.setField(service, "orderMetrics",
                new com.itxinfei.logistics.metrics.OrderMetrics(
                        new io.micrometer.core.instrument.simple.SimpleMeterRegistry()));
    }

    @Test
    @DisplayName("核心：订单停在非法中间态(4)时不落库且必须抛 409，禁止静默成功")
    public void testIllegalIntermediateStateThrowsWithoutWrite() {
        when(mapper.selectById(ORDER_ID)).thenReturn(order(OrderStatus.OUTLETS_WAREHOUSE.getCode()));

        XfException ex = assertThrows(XfException.class,
                () -> service.signForDelivery(ORDER_NO, true),
                "非法中间态必须显式报错，不能静默返回让上游误判成功");
        assertTrue(ex.getCode() == 409, "错误码应为 409，实际：" + ex.getCode());
        verify(mapper, never()).update(any(Order.class), any());
    }

    @Test
    @DisplayName("幂等：已到目标终态直接返回，不写库不结算")
    public void testAlreadyAtTargetIsIdempotent() {
        when(mapper.selectById(ORDER_ID)).thenReturn(order(OrderStatus.RECEIVED.getCode()));

        service.signForDelivery(ORDER_NO, true);

        verify(mapper, never()).update(any(Order.class), any());
        verify(settlementService, never()).settle(any(), any());
    }

    @Test
    @DisplayName("已到对方终态(拒收)时签收必须抛 409，不可逆")
    public void testOppositeFinalStateThrows() {
        when(mapper.selectById(ORDER_ID)).thenReturn(order(OrderStatus.REJECTION.getCode()));

        XfException ex = assertThrows(XfException.class,
                () -> service.signForDelivery(ORDER_NO, true));
        assertTrue(ex.getCode() == 409, "错误码应为 409，实际：" + ex.getCode());
        verify(mapper, never()).update(any(Order.class), any());
    }

    @Test
    @DisplayName("拒收方向同样受中间态保护：状态(4)时抛 409且不写库")
    public void testRejectionFromIllegalStateThrows() {
        when(mapper.selectById(ORDER_ID)).thenReturn(order(OrderStatus.IN_TRANSIT.getCode()));

        XfException ex = assertThrows(XfException.class,
                () -> service.signForDelivery(ORDER_NO, false));
        assertTrue(ex.getCode() == 409, "错误码应为 409，实际：" + ex.getCode());
        verify(mapper, never()).update(any(Order.class), any());
    }

    @Test
    @DisplayName("7→先补9再写10：两次条件写，第二次成功后触发结算一次")
    public void testFromOutletsExWarehouseAdvancesThenSigns() {
        // selectById 依次被调用：signForDelivery 入口、advance 内（此刻 CAS 尚未执行，仍为 7）、
        // 终态写入内（advance 的 CAS 已落库，读到 9）
        when(mapper.selectById(ORDER_ID))
                .thenReturn(order(OrderStatus.OUTLETS_EX_WAREHOUSE.getCode()))
                .thenReturn(order(OrderStatus.OUTLETS_EX_WAREHOUSE.getCode()))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()));
        when(mapper.update(any(Order.class), any())).thenReturn(1);

        service.signForDelivery(ORDER_NO, true);

        ArgumentCaptor<Order> entityCaptor = ArgumentCaptor.forClass(Order.class);
        verify(mapper, times(2)).update(entityCaptor.capture(), any());
        assertEquals(OrderStatus.DISPATCHING.getCode(), entityCaptor.getAllValues().get(0).getStatus(),
                "第一笔应把状态推进到派送中(9)");
        assertEquals(OrderStatus.RECEIVED.getCode(), entityCaptor.getAllValues().get(1).getStatus(),
                "第二笔应写入已签收(10)");
        verify(settlementService, times(1)).settle(eq(ORDER_NO), any());
    }

    @Test
    @DisplayName("8→补9→10 同样成立")
    public void testFromToBeDispatchedAdvancesThenSigns() {
        when(mapper.selectById(ORDER_ID))
                .thenReturn(order(OrderStatus.TO_BE_DISPATCHED.getCode()))
                .thenReturn(order(OrderStatus.TO_BE_DISPATCHED.getCode()))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()));
        when(mapper.update(any(Order.class), any())).thenReturn(1);

        service.signForDelivery(ORDER_NO, false);

        ArgumentCaptor<Order> entityCaptor = ArgumentCaptor.forClass(Order.class);
        verify(mapper, times(2)).update(entityCaptor.capture(), any());
        assertEquals(OrderStatus.REJECTION.getCode(), entityCaptor.getAllValues().get(1).getStatus(),
                "拒收应写入拒收(11)");
        // 拒收不触发结算
        verify(settlementService, never()).settle(any(), any());
    }

    @Test
    @DisplayName("已在派送中(9)：只写一次终态，不重复补 9")
    public void testFromDispatchingWritesFinalDirectly() {
        when(mapper.selectById(ORDER_ID))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()));
        when(mapper.update(any(Order.class), any())).thenReturn(1);

        service.signForDelivery(ORDER_NO, true);

        ArgumentCaptor<Order> entityCaptor = ArgumentCaptor.forClass(Order.class);
        verify(mapper, times(1)).update(entityCaptor.capture(), any());
        assertEquals(OrderStatus.RECEIVED.getCode(), entityCaptor.getValue().getStatus());
        verify(settlementService, times(1)).settle(eq(ORDER_NO), any());
    }

    @Test
    @DisplayName("终态写入影响 0 行（并发冲突）向上抛错，不被吞掉")
    public void testConcurrentConflictOnFinalWritePropagates() {
        when(mapper.selectById(ORDER_ID))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()));
        // 库中状态已被并发改动，条件更新命中 0 行
        when(mapper.update(any(Order.class), any())).thenReturn(0);

        XfException ex = assertThrows(XfException.class,
                () -> service.signForDelivery(ORDER_NO, true),
                "并发冲突必须抛错");
        assertTrue(ex.getMessage().contains("并发"), "异常信息应说明并发修改，实际：" + ex.getMessage());
    }

    @Test
    @DisplayName("结算失败(返回false)时登记待发箱补偿，不再静默丢应收单")
    public void testSettleFailureRegistersOutbox() {
        when(mapper.selectById(ORDER_ID))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()))
                .thenReturn(order(OrderStatus.DISPATCHING.getCode()));
        when(mapper.update(any(Order.class), any())).thenReturn(1);
        when(settlementService.settle(any(), any())).thenReturn(false);

        service.signForDelivery(ORDER_NO, true);

        verify(settlementService, times(1)).settle(eq(ORDER_NO), any());
        verify(settlementOutboxService, times(1)).publish(eq(ORDER_ID), any());
    }

    private Order order(Integer status) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setStatus(status);
        return order;
    }
}
