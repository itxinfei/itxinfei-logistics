package com.itxinfei.logistics.service.support.impl;

import com.itxinfei.logistics.common.enums.LicenseReminderStatus;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 证照提醒幂等同步（upsert）档位升级口径单测（Q-X38）。
 *
 * <p>不依赖 Spring / 数据库：spy 服务实例，桩掉 {@code getOne}/{@code count}/{@code updateById}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@DisplayName("证照提醒 upsert：同到期日档位升级")
class XfLicenseReminderServiceImplTest {

    private static final LocalDate DUE = LocalDate.of(2026, 12, 20);

    private XfLicenseReminderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = Mockito.spy(new XfLicenseReminderServiceImpl());
    }

    private XfLicenseReminder existing(int level) {
        XfLicenseReminder r = new XfLicenseReminder();
        r.setId(1L);
        r.setTenantId(10L);
        r.setSourceType(1);
        r.setLicenseType("行驶证");
        r.setLicenseId(100L);
        r.setOwnerId(5L);
        r.setDueDate(DUE);
        r.setLevel(level);
        r.setStatus(LicenseReminderStatus.REMINDED);
        return r;
    }

    /**
     * 同到期日、未处理、无同档位历史行 → 原地升级档位并刷新提醒时间（Q-X38 修复点）。
     */
    @Test
    @DisplayName("30 → 7：level 原地升级")
    void escalatesLevelOnSameDueDate() {
        XfLicenseReminder r = existing(30);
        doReturn(r).when(service).getOne(any());
        doReturn(0L).when(service).count(any());
        doReturn(true).when(service).updateById(any());

        service.upsert(1, "行驶证", 100L, 5L, DUE, 7, "粤A12345");

        assertEquals(7, r.getLevel());
        verify(service).updateById(r);
    }

    /**
     * 同档位历史行已存在（唯一键含 level）→ 不上调，只刷提醒时间，避免撞 uk。
     */
    @Test
    @DisplayName("同档位历史行存在：跳过升级，保留原 level")
    void skipsEscalateWhenLevelRowExists() {
        XfLicenseReminder r = existing(30);
        doReturn(r).when(service).getOne(any());
        doReturn(1L).when(service).count(any());
        doReturn(true).when(service).updateById(any());

        service.upsert(1, "行驶证", 100L, 5L, DUE, 7, "粤A12345");

        assertEquals(30, r.getLevel());
        verify(service).updateById(r);
    }

    /**
     * 档位未变 → 仍刷新提醒时间，不重复新建。
     */
    @Test
    @DisplayName("档位不变：只刷提醒时间")
    void keepsLevelWhenUnchanged() {
        XfLicenseReminder r = existing(7);
        doReturn(r).when(service).getOne(any());
        doReturn(true).when(service).updateById(any());

        service.upsert(1, "行驶证", 100L, 5L, DUE, 7, "粤A12345");

        assertEquals(7, r.getLevel());
        verify(service).updateById(r);
        verify(service, never()).save(any());
    }

    // ==================== Q-X40 换证在途（2026-12-26 拍板） ====================

    /**
     * 提交换证申请 → 状态置「在途」并记录受理凭证。
     */
    @Test
    @DisplayName("applyRenewal：进入换证在途并留痕凭证")
    void applyRenewalMarksRenewing() {
        XfLicenseReminder r = existing(7);
        doReturn(r).when(service).getById(1L);
        doReturn(true).when(service).updateById(any());

        service.applyRenewal(1L, 9L, "SQ20261226001", 5L);

        assertEquals(LicenseReminderStatus.RENEWING, r.getStatus());
        assertEquals(9L, r.getHandleBy());
        org.junit.jupiter.api.Assertions.assertTrue(
                r.getHandleRemark().contains("SQ20261226001"));
        verify(service).updateById(r);
    }

    @Test
    @DisplayName("applyRenewal：越权校验——ownerIdCheck 与归属人不符即拒")
    void applyRenewalRejectsOtherOwner() {
        XfLicenseReminder r = existing(7);
        doReturn(r).when(service).getById(1L);

        assertThrows(IllegalArgumentException.class,
                () -> service.applyRenewal(1L, 9L, "SQ1", 999L));
        verify(service, never()).updateById(any());
    }

    @Test
    @DisplayName("applyRenewal：已处理记录不允许再申请")
    void applyRenewalRejectsHandled() {
        XfLicenseReminder r = existing(7);
        r.setStatus(LicenseReminderStatus.HANDLED);
        doReturn(r).when(service).getById(1L);

        assertThrows(IllegalArgumentException.class,
                () -> service.applyRenewal(1L, 9L, null, 5L));
        verify(service, never()).updateById(any());
    }

    /**
     * 在途态是临时态：每日扫描不得把它改回「已提醒」。
     */
    @Test
    @DisplayName("upsert：换证在途态不被扫描覆盖")
    void upsertKeepsRenewingStatus() {
        XfLicenseReminder r = existing(7);
        r.setStatus(LicenseReminderStatus.RENEWING);
        doReturn(r).when(service).getOne(any());
        doReturn(true).when(service).updateById(any());

        service.upsert(1, "行驶证", 100L, 5L, DUE, 7, "粤A12345");

        assertEquals(LicenseReminderStatus.RENEWING, r.getStatus());
        verify(service).updateById(r);
    }
}
