package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.CashReceipt;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.mapper.CashReceiptMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C18 线下现金收款服务单测。
 *
 * <p>纯 Mockito，不启容器、不连库：mapper 走 mock，重点验证验收口径——
 * 凭证/金额/登录态后端强制校验、一单一笔幂等（含并发唯一键兜底）、
 * 待核对 → 已确认/有争议状态机条件更新，以及争议原因必填。</p>
 *
 * <p>实现说明：MP 3.5.14 新版 service 层（{@code com.baomidou.mybatisplus.spring}
 * + {@code IRepository}）的 {@code getOne} 入口与旧版不同，这里用 spy 直接桩掉
 * {@code getOne} 以与 MP 内部 mapper 方法签名解耦；{@code save/getById/update}
 * 仍走真实实现 + 注入的 mock baseMapper。</p>
 */
public class CashReceiptServiceImplTest {

    private static final long ORDER_ID = 920001L;
    private static final long DRIVER_ID = 7001L;
    private static final long RECEIPT_ID = 930001L;
    private static final long OPERATOR_ID = 88L;

    private CashReceiptMapper receiptMapper;
    private OrderMapper orderMapper;
    private CashReceiptServiceImpl service;

    /** LambdaWrapper 解析实体字段依赖 MP TableInfo 缓存，纯单测需手动初始化（同 OrderFeeServiceImplTest） */
    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, CashReceipt.class);
    }

    @BeforeEach
    void setUp() {
        receiptMapper = mock(CashReceiptMapper.class);
        orderMapper = mock(OrderMapper.class);
        service = spy(new CashReceiptServiceImpl(orderMapper));
        ReflectionTestUtils.setField(service, "baseMapper", receiptMapper);
        // 默认“无既有登记”；幂等/并发用例在方法内覆盖连续返回
        doReturn(null).when(service).getOne(any());

        Order order = new Order();
        order.setId(ORDER_ID);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order);
    }

    // ==================== helpers ====================

    private CashReceipt receipt(Integer status) {
        CashReceipt c = new CashReceipt();
        c.setId(RECEIPT_ID);
        c.setOrderId(ORDER_ID);
        c.setDriverId(DRIVER_ID);
        c.setAmount(new BigDecimal("88.50"));
        c.setPhotoUrl("https://file.example.com/a.jpg");
        c.setStatus(status);
        return c;
    }

    // ==================== 上报 ====================

    @Test
    @DisplayName("上报成功：待核对态、driverId/金额/凭证落库，凭证与备注 trim")
    void submitSuccess() {
        when(receiptMapper.insert(any(CashReceipt.class))).thenAnswer(inv -> {
            inv.getArgument(0, CashReceipt.class).setId(RECEIPT_ID);
            return 1;
        });

        CashReceipt saved = service.submit(ORDER_ID, DRIVER_ID, new BigDecimal("120.00"),
                "  https://file/x.jpg  ", " 现金两张 ");

        assertEquals(RECEIPT_ID, saved.getId());
        assertEquals(CashReceipt.STATUS_PENDING, saved.getStatus());
        assertEquals(DRIVER_ID, saved.getDriverId());
        assertEquals(0, new BigDecimal("120.00").compareTo(saved.getAmount()));
        assertEquals("https://file/x.jpg", saved.getPhotoUrl());
        assertEquals("现金两张", saved.getRemark());
        assertEquals(DRIVER_ID, saved.getCreateBy());
        assertTrue(saved.getCreateTime() != null);
        verify(receiptMapper, times(1)).insert(any(CashReceipt.class));
    }

    @Test
    @DisplayName("上报校验：订单/司机/金额/凭证非法或订单不存在一律拒绝且不落库")
    void submitGuards() {
        // 订单ID为空 → 400
        XfException eOrderNull = assertThrows(XfException.class,
                () -> service.submit(null, DRIVER_ID, BigDecimal.TEN, "u", null));
        assertEquals(400, eOrderNull.getCode());

        // 司机登录态缺失 → 401
        XfException eDriverNull = assertThrows(XfException.class,
                () -> service.submit(ORDER_ID, null, BigDecimal.TEN, "u", null));
        assertEquals(401, eDriverNull.getCode());

        // 金额为空 / 0 / 负数 → 400
        assertThrows(XfException.class,
                () -> service.submit(ORDER_ID, DRIVER_ID, null, "u", null));
        assertThrows(XfException.class,
                () -> service.submit(ORDER_ID, DRIVER_ID, BigDecimal.ZERO, "u", null));
        assertThrows(XfException.class,
                () -> service.submit(ORDER_ID, DRIVER_ID, new BigDecimal("-1"), "u", null));

        // 凭证空白 → 400（后端强制，不能只靠前端）
        XfException ePhoto = assertThrows(XfException.class,
                () -> service.submit(ORDER_ID, DRIVER_ID, BigDecimal.TEN, "   ", null));
        assertEquals(400, ePhoto.getCode());

        // 订单不存在 / 跨租户（租户插件过滤后为 null）→ 400
        when(orderMapper.selectById(ORDER_ID)).thenReturn(null);
        XfException eNoOrder = assertThrows(XfException.class,
                () -> service.submit(ORDER_ID, DRIVER_ID, BigDecimal.TEN, "u", null));
        assertEquals(400, eNoOrder.getCode());

        verify(receiptMapper, never()).insert(any(CashReceipt.class));
    }

    @Test
    @DisplayName("幂等：同订单已有登记（含已核对）直接返回原记录，绝不 insert")
    void submitIdempotentReturnsExisting() {
        CashReceipt existing = receipt(CashReceipt.STATUS_CONFIRMED);
        doReturn(existing).when(service).getOne(any());

        // 即使本次上报金额/凭证不同，也返回既有记录，不新建
        CashReceipt result = service.submit(ORDER_ID, DRIVER_ID, new BigDecimal("999.00"),
                "https://file/new.jpg", null);

        assertSame(existing, result);
        assertEquals(RECEIPT_ID, result.getId());
        verify(receiptMapper, never()).insert(any(CashReceipt.class));
    }

    @Test
    @DisplayName("并发重复：insert 撞 uk_order_id 唯一键后回查返回既有记录，不向上抛")
    void submitDuplicateKeyRaceFallsBackToExisting() {
        CashReceipt raced = receipt(CashReceipt.STATUS_PENDING);
        // 第一次查重为 null；insert 撞键后 catch 内第二次回查得到并发事务落库的记录
        doReturn(null).doReturn(raced).when(service).getOne(any());
        when(receiptMapper.insert(any(CashReceipt.class)))
                .thenThrow(new DuplicateKeyException("uk_order_id"));

        CashReceipt result = service.submit(ORDER_ID, DRIVER_ID, BigDecimal.TEN, "u", null);

        assertSame(raced, result);
        verify(receiptMapper, times(1)).insert(any(CashReceipt.class));
    }

    // ==================== 财务确认 ====================

    @Test
    @DisplayName("确认成功：待核对单走条件更新，返回影响行数 1")
    void confirmSuccess() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(CashReceipt.STATUS_PENDING));
        when(receiptMapper.update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class)))
                .thenReturn(1);

        int rows = service.confirm(RECEIPT_ID, OPERATOR_ID, "财务核对无误");

        assertEquals(1, rows);
        verify(receiptMapper).update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("确认拒绝：已确认/争议单不可再改，不执行 update")
    void confirmRejectsNonPending() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(CashReceipt.STATUS_CONFIRMED));

        XfException ex = assertThrows(XfException.class,
                () -> service.confirm(RECEIPT_ID, OPERATOR_ID, null));
        assertEquals(400, ex.getCode());
        verify(receiptMapper, never())
                .update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("确认：收款记录不存在抛 400，不 update")
    void confirmNotFound() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(null);

        assertThrows(XfException.class, () -> service.confirm(RECEIPT_ID, OPERATOR_ID, null));
        verify(receiptMapper, never())
                .update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class));
    }

    // ==================== 财务争议 ====================

    @Test
    @DisplayName("争议成功：待核对单且原因非空 → 条件更新为争议态")
    void disputeSuccess() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(CashReceipt.STATUS_PENDING));
        when(receiptMapper.update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class)))
                .thenReturn(1);

        int rows = service.dispute(RECEIPT_ID, OPERATOR_ID, "金额与凭证不符");

        assertEquals(1, rows);
        verify(receiptMapper).update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("争议：原因为空白直接 400，且先于查库，不 selectById / 不 update")
    void disputeBlankReasonRejectedBeforeLoad() {
        XfException ex = assertThrows(XfException.class,
                () -> service.dispute(RECEIPT_ID, OPERATOR_ID, "   "));
        assertEquals(400, ex.getCode());
        verify(receiptMapper, never()).selectById(any());
        verify(receiptMapper, never())
                .update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("争议拒绝：非待核对态（已争议）不可再次标记，不 update")
    void disputeRejectsNonPending() {
        when(receiptMapper.selectById(RECEIPT_ID)).thenReturn(receipt(CashReceipt.STATUS_DISPUTED));

        assertThrows(XfException.class,
                () -> service.dispute(RECEIPT_ID, OPERATOR_ID, "再次争议"));
        verify(receiptMapper, never())
                .update(ArgumentMatchers.<CashReceipt>isNull(), any(LambdaUpdateWrapper.class));
    }
}
