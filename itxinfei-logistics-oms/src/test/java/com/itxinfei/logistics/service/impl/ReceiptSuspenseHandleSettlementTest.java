/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：回单挂账处理解除阻断后重跑应收结算（POD-02）单元测试
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.ReceiptSuspense;
import com.itxinfei.logistics.mapper.ReceiptSuspenseMapper;
import com.itxinfei.logistics.service.SettlementService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 回单挂账处理解除阻断后重跑应收结算（POD-02）单元测试。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li>待处理挂账成功更新 → 按挂账的订单ID触发一次结算重跑（无运单ID传 null）；</li>
 *   <li>更新未命中（已被处理/并发）→ 不触发；</li>
 *   <li>结算重跑抛异常 → 挂账处理结果不受影响；</li>
 *   <li>挂账已非待处理 → 400 拒绝，不触发。</li>
 * </ol>
 */
@DisplayName("回单挂账解除后重跑结算")
class ReceiptSuspenseHandleSettlementTest {

    private static final Long SUSPENSE_ID = 6001L;
    private static final Long ORDER_ID = 8801L;

    private ReceiptSuspenseMapper mapper;
    private SettlementService settlementService;
    private ReceiptSuspenseServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // MyBatis-Plus lambda 列缓存：无 Spring 容器时需手动初始化
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ReceiptSuspense.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(ReceiptSuspenseMapper.class);
        settlementService = mock(SettlementService.class);
        service = new ReceiptSuspenseServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "settlementService", settlementService);
    }

    private ReceiptSuspense suspense(Integer status) {
        ReceiptSuspense entity = new ReceiptSuspense();
        entity.setId(SUSPENSE_ID);
        entity.setOrderId(ORDER_ID);
        entity.setStatus(status);
        return entity;
    }

    @Test
    @DisplayName("待处理挂账处理成功：解除阻断并触发一次结算重跑")
    void handle_success_triggersSettlement() {
        when(mapper.selectById(SUSPENSE_ID)).thenReturn(suspense(ReceiptSuspense.STATUS_PENDING));
        when(mapper.update(isNull(), any(Wrapper.class))).thenReturn(1);

        int rows = service.handle(SUSPENSE_ID, ReceiptSuspense.STATUS_VERIFIED, "/files/receipt.jpg", "已核销", 1000L);

        assertEquals(1, rows, "应更新 1 行");
        verify(settlementService).settle(String.valueOf(ORDER_ID), null);
    }

    @Test
    @DisplayName("更新未命中：不触发结算重跑")
    void handle_noRowUpdated_skipsSettlement() {
        when(mapper.selectById(SUSPENSE_ID)).thenReturn(suspense(ReceiptSuspense.STATUS_PENDING));
        when(mapper.update(isNull(), any(Wrapper.class))).thenReturn(0);

        int rows = service.handle(SUSPENSE_ID, ReceiptSuspense.STATUS_UPLOADED, null, "已补传", 1000L);

        assertEquals(0, rows);
        verify(settlementService, never()).settle(any(), any());
    }

    @Test
    @DisplayName("结算重跑抛异常：挂账处理仍成功返回")
    void handle_settlementFails_doesNotBreakHandle() {
        when(mapper.selectById(SUSPENSE_ID)).thenReturn(suspense(ReceiptSuspense.STATUS_PENDING));
        when(mapper.update(isNull(), any(Wrapper.class))).thenReturn(1);
        when(settlementService.settle(String.valueOf(ORDER_ID), null))
                .thenThrow(new RuntimeException("结算异常"));

        int rows = service.handle(SUSPENSE_ID, ReceiptSuspense.STATUS_VERIFIED, "/files/receipt.jpg", null, 1000L);

        assertEquals(1, rows, "结算异常不应影响挂账处理结果");
    }

    @Test
    @DisplayName("挂账已处理：400 拒绝且不触发结算重跑")
    void handle_alreadyHandled_rejects() {
        when(mapper.selectById(SUSPENSE_ID)).thenReturn(suspense(ReceiptSuspense.STATUS_VERIFIED));

        XfException ex = assertThrows(XfException.class,
                () -> service.handle(SUSPENSE_ID, ReceiptSuspense.STATUS_UPLOADED, null, null, 1000L));

        assertEquals("该挂账已处理，无需重复操作", ex.getMessage());
        verify(settlementService, never()).settle(any(), any());
    }
}
