/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：发票红冲（红字发票）口径测试（P0-6c）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.Invoice;
import com.itxinfei.logistics.mapper.InvoiceMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 红冲口径测试。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li><b>金额不改原票</b>：红票金额 = -原票金额；原票 updateById 只带 id/status/updateBy/updateTime，
 *       不带 amount、不带 invoiceNo。</li>
 *   <li><b>一蓝一红</b>：同原票已有未作废红票 → 幂等拒绝（不再 insert）。</li>
 *   <li><b>红票不可再红冲</b>：invoiceKind=2 时直接拒绝。</li>
 *   <li><b>状态闸口</b>：只有已开具(3)/已邮寄(4)可冲，待申请(1)/已作废(5)/已红冲(6) 一律拒绝。</li>
 * </ol>
 */
@DisplayName("发票红冲（红字发票）")
public class InvoiceRedTest {

    private static final Long ORIGIN_ID = 7001L;
    private static final Long NEW_ID = 8888L;

    private InvoiceMapper invoiceMapper;
    private InvoiceServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Invoice.class);
    }

    @BeforeEach
    void setUp() {
        invoiceMapper = mock(InvoiceMapper.class);
        when(invoiceMapper.selectCount(any())).thenReturn(0L);
        when(invoiceMapper.insert(any(Invoice.class))).thenReturn(1);
        when(invoiceMapper.updateById(any(Invoice.class))).thenReturn(1);
        // 条件更新（CAS）：默认抢占成功
        when(invoiceMapper.update(any(Invoice.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        service = new InvoiceServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", invoiceMapper);
        CustomIdGenerator idGenerator = mock(CustomIdGenerator.class);
        when(idGenerator.nextId(any())).thenReturn(NEW_ID);
        ReflectionTestUtils.setField(service, "idGenerator", idGenerator);
    }

    private Invoice blue(int status) {
        Invoice inv = new Invoice();
        inv.setId(ORIGIN_ID);
        inv.setBillId(9001L);
        inv.setCustomerId("2001");
        inv.setAmount(new BigDecimal("1200.00"));
        inv.setType(Invoice.TYPE_GENERAL);
        inv.setStatus(status);
        inv.setInvoiceKind(Invoice.KIND_BLUE);
        inv.setInvoiceNo("TEST-20261219120000000");
        inv.setTaxNo("91420100MA4K000001");
        return inv;
    }

    @Test
    @DisplayName("已开具蓝票红冲 → 生成等额负数红票，原票转 6 且金额不动")
    void redIssue_issuedBlue_producesNegativeRedAndKeepsOriginalAmount() {
        when(invoiceMapper.selectById(ORIGIN_ID)).thenReturn(blue(Invoice.STATUS_ISSUED));

        Invoice red = service.redIssue(ORIGIN_ID, "  客户退单  ", 66L);

        assertNotNull(red);
        assertEquals(NEW_ID, red.getId());
        assertEquals(0, new BigDecimal("-1200.00").compareTo(red.getAmount()), "红票金额必须等于 -原票金额");
        assertEquals(Invoice.KIND_RED, red.getInvoiceKind());
        assertEquals(ORIGIN_ID, red.getOriginalInvoiceId());
        assertEquals(Invoice.STATUS_ISSUED, red.getStatus(), "红票自身是已开具状态");
        assertEquals("客户退单", red.getRedReason(), "红冲原因需去首尾空格后落库");
        assertEquals(9001L, red.getBillId());
        assertEquals("2001", red.getCustomerId());
        assertTrue(red.getInvoiceNo().startsWith("TEST-R-"), "红票号需与原票号可区分");
        assertNotNull(red.getInvoiceTime());

        // 原票只迁移状态：amount / invoiceNo 不得进 update 语句；走带状态条件的 CAS，不用 updateById
        org.mockito.ArgumentCaptor<Invoice> captor = org.mockito.ArgumentCaptor.forClass(Invoice.class);
        org.mockito.ArgumentCaptor<LambdaUpdateWrapper<Invoice>> wrapperCaptor =
                org.mockito.ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(invoiceMapper).update(captor.capture(), wrapperCaptor.capture());
        Invoice upd = captor.getValue();
        assertNull(upd.getId(), "CAS 由 wrapper 约束 id，实体无需带 id");
        assertEquals(Invoice.STATUS_RED, upd.getStatus());
        assertNull(upd.getAmount(), "原票金额列不得被 UPDATE（单据不可变红线）");
        assertNull(upd.getInvoiceNo(), "原票发票号不得被改写");
        String targetSql = wrapperCaptor.getValue().getTargetSql();
        assertTrue(targetSql.contains("id") && targetSql.contains("status"),
                "抢占条件必须同时限定 id 与旧状态: " + targetSql);
        verify(invoiceMapper, never()).updateById(any(Invoice.class));
    }

    @Test
    @DisplayName("并发抢占失败（影响行数0）→ 红冲拒绝且不插红票")
    void redIssue_concurrentClaimRejected() {
        when(invoiceMapper.selectById(ORIGIN_ID)).thenReturn(blue(Invoice.STATUS_ISSUED));
        when(invoiceMapper.update(any(Invoice.class), any(LambdaUpdateWrapper.class))).thenReturn(0);

        Invoice red = service.redIssue(ORIGIN_ID, "并发点击", 66L);

        assertNull(red);
        verify(invoiceMapper, never()).insert(any(Invoice.class));
        verify(invoiceMapper, never()).updateById(any(Invoice.class));
    }

    @Test
    @DisplayName("已邮寄蓝票同样可红冲")
    void redIssue_mailedBlue_allowed() {
        when(invoiceMapper.selectById(ORIGIN_ID)).thenReturn(blue(Invoice.STATUS_MAILED));

        Invoice red = service.redIssue(ORIGIN_ID, "开票信息有误", 66L);

        assertNotNull(red);
        assertEquals(Invoice.KIND_RED, red.getInvoiceKind());
    }

    @Test
    @DisplayName("同一蓝票已有未作废红票 → 幂等拒绝，不再插入")
    void redIssue_duplicateRejected() {
        when(invoiceMapper.selectById(ORIGIN_ID)).thenReturn(blue(Invoice.STATUS_ISSUED));
        when(invoiceMapper.selectCount(any())).thenReturn(1L);

        Invoice red = service.redIssue(ORIGIN_ID, "重复点击", 66L);

        assertNull(red);
        verify(invoiceMapper, never()).insert(any(Invoice.class));
        verify(invoiceMapper, never()).updateById(any(Invoice.class));
    }

    @Test
    @DisplayName("红字发票不可再红冲")
    void redIssue_redCannotBeRedAgain() {
        Invoice redTicket = blue(Invoice.STATUS_ISSUED);
        redTicket.setInvoiceKind(Invoice.KIND_RED);
        when(invoiceMapper.selectById(ORIGIN_ID)).thenReturn(redTicket);

        assertNull(service.redIssue(ORIGIN_ID, "再冲一次", 66L));
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    @DisplayName("待申请 / 已作废 / 已红冲状态不可红冲")
    void redIssue_illegalStatusRejected() {
        for (int status : new int[]{Invoice.STATUS_APPLIED, Invoice.STATUS_REQUESTED,
                Invoice.STATUS_VOIDED, Invoice.STATUS_RED}) {
            setUp();
            when(invoiceMapper.selectById(ORIGIN_ID)).thenReturn(blue(status));
            assertNull(service.redIssue(ORIGIN_ID, "状态不合法", 66L), "status=" + status + " 不应允许红冲");
            verify(invoiceMapper, never()).insert(any(Invoice.class));
        }
    }

    @Test
    @DisplayName("原因必填 / 原票不存在")
    void redIssue_reasonRequiredAndOriginMustExist() {
        assertThrows(IllegalArgumentException.class, () -> service.redIssue(ORIGIN_ID, "   ", 66L));
        assertNull(service.redIssue(ORIGIN_ID, "查无此票", 66L));
    }
}
