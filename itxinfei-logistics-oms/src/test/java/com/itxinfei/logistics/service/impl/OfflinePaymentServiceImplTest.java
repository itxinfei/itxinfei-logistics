package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.OfflinePaymentRecord;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.OfflinePaymentRecordMapper;
import com.itxinfei.logistics.mapper.SettlementOrderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C18-POD-09 对公转账到账登记与核销单测（《133》AC-3）。
 *
 * <p>纯 Mockito，不启容器、不连库：覆盖回单号幂等、sys_config 可配规则（单笔上限/必填项/双人复核）、
 * 核销后结算单已结算金额同步、重复核销幂等、争议不计入核销金额。</p>
 */
public class OfflinePaymentServiceImplTest {

    private static final long RECORD_ID = 940001L;
    private static final long SETTLEMENT_ID = 950001L;
    private static final long SUBMITTER_ID = 88L;
    private static final long REVIEWER_ID = 99L;

    private OfflinePaymentRecordMapper paymentMapper;
    private SettlementOrderMapper settlementMapper;
    private DynamicConfigService dynamicConfigService;
    private OfflinePaymentServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OfflinePaymentRecord.class);
        TableInfoHelper.initTableInfo(assistant, SettlementOrder.class);
    }

    @BeforeEach
    void setUp() {
        paymentMapper = mock(OfflinePaymentRecordMapper.class);
        settlementMapper = mock(SettlementOrderMapper.class);
        dynamicConfigService = mock(DynamicConfigService.class);
        service = spy(new OfflinePaymentServiceImpl(settlementMapper));
        ReflectionTestUtils.setField(service, "baseMapper", paymentMapper);
        ReflectionTestUtils.setField(service, "dynamicConfigService", dynamicConfigService);
        doReturn(null).when(service).getOne(any());

        // 默认配置：双人复核开启、单笔上限 10000000、四项必填
        when(dynamicConfigService.getBoolean("offline.payment.review-enabled", true)).thenReturn(true);
        when(dynamicConfigService.get("offline.payment.max-amount", "10000000.00")).thenReturn("10000000.00");
        when(dynamicConfigService.get("offline.payment.required-fields", "receiptNo,payerName,amount,settlementOrderId"))
                .thenReturn("receiptNo,payerName,amount,settlementOrderId");

        SettlementOrder settlement = new SettlementOrder();
        settlement.setId(SETTLEMENT_ID);
        settlement.setDirection(1);
        settlement.setStatus(1);
        settlement.setReceivableAmount(new BigDecimal("1000.00"));
        settlement.setSettledAmount(BigDecimal.ZERO);
        when(settlementMapper.selectById(SETTLEMENT_ID)).thenReturn(settlement);
    }

    private OfflinePaymentRecord pendingRecord() {
        OfflinePaymentRecord r = new OfflinePaymentRecord();
        r.setId(RECORD_ID);
        r.setReceiptNo("BANK-20261226-001");
        r.setPayerName("某某有限公司");
        r.setAmount(new BigDecimal("400.00"));
        r.setSettlementOrderId(SETTLEMENT_ID);
        r.setStatus(OfflinePaymentRecord.STATUS_PENDING);
        r.setCreateBy(SUBMITTER_ID);
        return r;
    }

    @Test
    @DisplayName("录款成功：待核销态、回单号与付款方 trim、默认必填项校验通过")
    void submitSuccess() {
        when(paymentMapper.insert(any(OfflinePaymentRecord.class))).thenAnswer(inv -> {
            inv.getArgument(0, OfflinePaymentRecord.class).setId(RECORD_ID);
            return 1;
        });

        OfflinePaymentRecord saved = service.submit("  BANK-001  ", "  某某公司  ",
                new BigDecimal("400.00"), SETTLEMENT_ID, SUBMITTER_ID, " 备注 ");

        assertEquals(RECORD_ID, saved.getId());
        assertEquals(OfflinePaymentRecord.STATUS_PENDING, saved.getStatus());
        assertEquals("BANK-001", saved.getReceiptNo());
        assertEquals("某某公司", saved.getPayerName());
        assertEquals("备注", saved.getRemark());
        assertEquals(SUBMITTER_ID, saved.getCreateBy());
        assertNotNull(saved.getCreateTime());
        verify(paymentMapper, times(1)).insert(any(OfflinePaymentRecord.class));
    }

    @Test
    @DisplayName("重复回单号幂等返回既有记录，不重复落库")
    void submitDuplicateIdempotent() {
        OfflinePaymentRecord existing = pendingRecord();
        doReturn(existing).when(service).getOne(any());

        OfflinePaymentRecord result = service.submit("BANK-20261226-001", "某某有限公司",
                new BigDecimal("400.00"), SETTLEMENT_ID, SUBMITTER_ID, null);

        assertEquals(RECORD_ID, result.getId());
        verify(paymentMapper, never()).insert(any(OfflinePaymentRecord.class));
    }

    @Test
    @DisplayName("超 sys_config 单笔上限拒绝录款")
    void submitOverMaxAmountRejected() {
        XfException ex = assertThrows(XfException.class, () -> service.submit("BANK-BIG", "某某公司",
                new BigDecimal("10000000.01"), SETTLEMENT_ID, SUBMITTER_ID, null));
        assertEquals(400, ex.getCode());
        verify(paymentMapper, never()).insert(any(OfflinePaymentRecord.class));
    }

    @Test
    @DisplayName("必填项可配：required-fields 不含 settlementOrderId 时允许先录款后关联")
    void submitRequiredFieldsConfigurable() {
        when(dynamicConfigService.get("offline.payment.required-fields", "receiptNo,payerName,amount,settlementOrderId"))
                .thenReturn("receiptNo,payerName,amount");
        when(paymentMapper.insert(any(OfflinePaymentRecord.class))).thenReturn(1);

        OfflinePaymentRecord saved = service.submit("BANK-NO-SETTLEMENT", "某某公司",
                new BigDecimal("50.00"), null, SUBMITTER_ID, null);

        assertEquals(OfflinePaymentRecord.STATUS_PENDING, saved.getStatus());
        verify(paymentMapper, times(1)).insert(any(OfflinePaymentRecord.class));
    }

    @Test
    @DisplayName("核销成功：回单 CONFIRMED，结算单已结算金额累加且满额置已结算(2)")
    void confirmSuccess() {
        doReturn(pendingRecord()).when(service).getById(RECORD_ID);
        when(paymentMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(settlementMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        int rows = service.confirm(RECORD_ID, REVIEWER_ID, null);

        assertEquals(1, rows);
        verify(paymentMapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
        verify(settlementMapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("重复核销幂等：条件更新不匹配时不重复累加结算单")
    void confirmRepeatedIdempotent() {
        doReturn(pendingRecord()).when(service).getById(RECORD_ID);
        when(paymentMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        assertEquals(0, service.confirm(RECORD_ID, REVIEWER_ID, null));
        verify(settlementMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("双人复核开启时核销人不得与录款人相同")
    void confirmDualReviewRejected() {
        doReturn(pendingRecord()).when(service).getById(RECORD_ID);

        XfException ex = assertThrows(XfException.class, () -> service.confirm(RECORD_ID, SUBMITTER_ID, null));
        assertEquals(400, ex.getCode());
        verify(paymentMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("标记争议：原因必填，且不计入结算单核销金额")
    void disputeNoSettlementUpdate() {
        doReturn(pendingRecord()).when(service).getById(RECORD_ID);
        when(paymentMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        XfException noReason = assertThrows(XfException.class, () -> service.dispute(RECORD_ID, REVIEWER_ID, "  "));
        assertEquals(400, noReason.getCode());

        assertEquals(1, service.dispute(RECORD_ID, REVIEWER_ID, " 回单金额不符 "));
        verify(settlementMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }
}
