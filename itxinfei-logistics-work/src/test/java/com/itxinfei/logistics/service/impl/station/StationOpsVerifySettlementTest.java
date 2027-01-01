/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：回单核销后触发应收结算重跑（POD-02）单元测试
 */
package com.itxinfei.logistics.service.impl.station;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.station.WorkReceipt;
import com.itxinfei.logistics.feign.SettlementRetryFeign;
import com.itxinfei.logistics.mapper.station.WorkReceiptMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 回单核销触发应收结算重跑（POD-02）单元测试。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li>已归档回单核销成功 → 状态改已核销，并按订单/运单触发一次结算重跑；</li>
 *   <li>Feign 抛异常 → 核销本身不失败（fail-open）；</li>
 *   <li>回单无 orderId → 不触发；</li>
 *   <li>状态不是已归档 → 400 拒绝，不触发。</li>
 * </ol>
 */
@DisplayName("回单核销触发应收结算")
class StationOpsVerifySettlementTest {

    private static final Long RECEIPT_ID = 7001L;
    private static final Long ORDER_ID = 8801L;
    private static final Long TRANSPORT_ORDER_ID = 9901L;

    private WorkReceiptMapper receiptMapper;
    private SettlementRetryFeign settlementRetryFeign;
    private StationOpsServiceImpl service;

    @BeforeEach
    void setUp() {
        receiptMapper = mock(WorkReceiptMapper.class);
        settlementRetryFeign = mock(SettlementRetryFeign.class);
        service = new StationOpsServiceImpl();
        ReflectionTestUtils.setField(service, "receiptMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "settlementRetryFeign", settlementRetryFeign);
    }

    private WorkReceipt receipt(Integer state, Long orderId, Long transportOrderId) {
        WorkReceipt entity = new WorkReceipt();
        entity.setId(RECEIPT_ID);
        entity.setState(state);
        entity.setOrderId(orderId);
        entity.setTransportOrderId(transportOrderId);
        return entity;
    }

    @Test
    @DisplayName("已归档回单核销成功：改已核销并触发一次结算重跑")
    void verify_archived_updatesStateAndTriggersSettlement() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(WorkReceipt.STATE_ARCHIVED, ORDER_ID, TRANSPORT_ORDER_ID));

        service.verify(RECEIPT_ID, 1000L);

        ArgumentCaptor<WorkReceipt> captor = ArgumentCaptor.forClass(WorkReceipt.class);
        verify(receiptMapper).updateById(captor.capture());
        assertEquals(WorkReceipt.STATE_VERIFIED, captor.getValue().getState(), "状态应为已核销");
        assertEquals(1000L, captor.getValue().getVerifyBy(), "核销人应为操作人");
        verify(settlementRetryFeign).settleRetry(String.valueOf(ORDER_ID), String.valueOf(TRANSPORT_ORDER_ID));
    }

    @Test
    @DisplayName("结算重跑抛异常：核销仍成功（fail-open）")
    void verify_settlementFails_stillVerified() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(WorkReceipt.STATE_ARCHIVED, ORDER_ID, TRANSPORT_ORDER_ID));
        org.mockito.Mockito.doThrow(new RuntimeException("oms 不可用"))
                .when(settlementRetryFeign).settleRetry(any(), any());

        service.verify(RECEIPT_ID, 1000L);

        ArgumentCaptor<WorkReceipt> captor = ArgumentCaptor.forClass(WorkReceipt.class);
        verify(receiptMapper).updateById(captor.capture());
        assertEquals(WorkReceipt.STATE_VERIFIED, captor.getValue().getState(), "核销状态不受结算失败影响");
    }

    @Test
    @DisplayName("回单无订单ID：不触发结算重跑")
    void verify_noOrderId_skipsSettlement() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(WorkReceipt.STATE_ARCHIVED, null, TRANSPORT_ORDER_ID));

        service.verify(RECEIPT_ID, 1000L);

        verify(receiptMapper).updateById(any(WorkReceipt.class));
        verify(settlementRetryFeign, never()).settleRetry(any(), any());
    }

    @Test
    @DisplayName("状态不是已归档：400 拒绝且不触发结算重跑")
    void verify_notArchived_rejects() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(WorkReceipt.STATE_UPLOADED, ORDER_ID, TRANSPORT_ORDER_ID));

        XfException ex = assertThrows(XfException.class, () -> service.verify(RECEIPT_ID, 1000L));

        assertTrue(ex.getMessage().contains("仅已归档回单可核销"), "错误信息应说明状态不合法");
        verify(receiptMapper, never()).updateById(any(WorkReceipt.class));
        verify(settlementRetryFeign, never()).settleRetry(any(), any());
    }
}
