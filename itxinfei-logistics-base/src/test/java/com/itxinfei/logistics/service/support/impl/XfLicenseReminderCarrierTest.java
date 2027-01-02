package com.itxinfei.logistics.service.support.impl;

import com.itxinfei.logistics.common.enums.LicenseReminderLevel;
import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;
import com.itxinfei.logistics.mapper.carrier.XfCarrierMapper;
import com.itxinfei.logistics.mapper.support.XfTruckMaintenanceMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckLicenseMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.mapper.user.XfTruckDriverLicenseMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * CAP-01：承运商道路运输许可证到期纳入提醒扫描 + 登记新到期日回写 base_carrier.license_expiry。
 *
 * <p>不依赖 Spring / 数据库：spy 服务实例，反射注入桩 mapper 与固定业务时钟。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("CAP-01 承运商道路运输许可证到期提醒")
class XfLicenseReminderCarrierTest {

    /** 基准日 2026-12-20（东八区） */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T02:00:00Z"), ZoneOffset.ofHours(8));

    private static final List<Integer> THRESHOLDS = List.of(30, 15, 7);

    private XfLicenseReminderServiceImpl service;
    private XfCarrierMapper carrierMapper;

    @BeforeEach
    void setUp() throws Exception {
        service = Mockito.spy(new XfLicenseReminderServiceImpl());
        carrierMapper = Mockito.mock(XfCarrierMapper.class);

        XfTruckLicenseMapper truckLicenseMapper = Mockito.mock(XfTruckLicenseMapper.class);
        XfTruckDriverLicenseMapper driverLicenseMapper = Mockito.mock(XfTruckDriverLicenseMapper.class);
        XfTruckMapper truckMapper = Mockito.mock(XfTruckMapper.class);
        XfTruckMaintenanceMapper maintenanceMapper = Mockito.mock(XfTruckMaintenanceMapper.class);
        Mockito.when(truckLicenseMapper.selectAllForScan()).thenReturn(List.of());
        Mockito.when(driverLicenseMapper.selectAllForScan()).thenReturn(List.of());
        Mockito.when(truckMapper.selectIdAndPlateAll()).thenReturn(List.of());
        Mockito.when(maintenanceMapper.selectAllForScan()).thenReturn(List.of());

        setField("truckLicenseMapper", truckLicenseMapper);
        setField("driverLicenseMapper", driverLicenseMapper);
        setField("truckMapper", truckMapper);
        setField("truckMaintenanceMapper", maintenanceMapper);
        setField("carrierMapper", carrierMapper);
        setField("bizClock", CLOCK);
    }

    private void setField(String name, Object value) throws Exception {
        Field field = XfLicenseReminderServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private XfCarrier carrier(LocalDate licenseExpiry) {
        XfCarrier c = new XfCarrier();
        c.setId(88L);
        c.setTenantId(1L);
        c.setName("测试承运商");
        c.setStatus(1);
        c.setLicenseExpiry(licenseExpiry);
        return c;
    }

    private List<XfLicenseReminder> scanOnce(XfCarrier... carriers) {
        Mockito.when(carrierMapper.selectAllForScan()).thenReturn(List.of(carriers));
        doReturn(null).when(service).getOne(any());
        List<XfLicenseReminder> saved = new ArrayList<>();
        doReturn(true).when(service).save(org.mockito.ArgumentMatchers.argThat(r -> {
            saved.add((XfLicenseReminder) r);
            return true;
        }));
        service.scanAndRemind(THRESHOLDS);
        return saved;
    }

    @Test
    @DisplayName("许可证 15 天内到期 → 来源 5 + 类型「道路运输许可证」")
    void carrierLicenseDueSaved() {
        List<XfLicenseReminder> saved = scanOnce(carrier(LocalDate.of(2027, 1, 3)));

        assertEquals(1, saved.size());
        assertEquals(LicenseTypes.SOURCE_CARRIER, saved.get(0).getSourceType());
        assertEquals(LicenseTypes.CARRIER_LICENSE, saved.get(0).getLicenseType());
        assertEquals(88L, saved.get(0).getLicenseId());
        assertEquals(88L, saved.get(0).getOwnerId());
        assertEquals("测试承运商", saved.get(0).getOwnerName());
        assertEquals(15, saved.get(0).getLevel());
    }

    @Test
    @DisplayName("已过期 → 档位 0（已过期）")
    void expiredCarrierLicenseSaved() {
        List<XfLicenseReminder> saved = scanOnce(carrier(LocalDate.of(2026, 12, 19)));

        assertEquals(1, saved.size());
        assertEquals(LicenseReminderLevel.EXPIRED, saved.get(0).getLevel());
    }

    @Test
    @DisplayName("超过 30 天不产生提醒")
    void noReminderForFarDueDate() {
        List<XfLicenseReminder> saved = scanOnce(carrier(LocalDate.of(2027, 6, 30)));

        assertTrue(saved.isEmpty());
        verify(service, never()).save(any());
    }

    @Test
    @DisplayName("处理提醒登记新到期日 → 回写 base_carrier.license_expiry")
    void handleWritesBackCarrierLicenseExpiry() {
        XfLicenseReminder reminder = new XfLicenseReminder();
        reminder.setId(9L);
        reminder.setTenantId(1L);
        reminder.setSourceType(LicenseTypes.SOURCE_CARRIER);
        reminder.setLicenseType(LicenseTypes.CARRIER_LICENSE);
        reminder.setLicenseId(88L);
        reminder.setOwnerId(88L);
        reminder.setDueDate(LocalDate.of(2027, 1, 3));
        reminder.setLevel(15);

        doReturn(reminder).when(service).getById(9L);
        doReturn(true).when(service).updateById(any());
        Mockito.when(carrierMapper.selectById(88L)).thenReturn(carrier(LocalDate.of(2027, 1, 3)));
        ArgumentCaptor<XfCarrier> captor = ArgumentCaptor.forClass(XfCarrier.class);

        service.handle(9L, 1000L, null, LocalDate.of(2028, 3, 31));

        verify(carrierMapper).updateById(captor.capture());
        assertEquals(LocalDate.of(2028, 3, 31), captor.getValue().getLicenseExpiry());
    }

    @Test
    @DisplayName("承运商不存在 → 拒绝回写")
    void handleRejectsMissingCarrier() {
        XfLicenseReminder reminder = new XfLicenseReminder();
        reminder.setId(9L);
        reminder.setTenantId(1L);
        reminder.setSourceType(LicenseTypes.SOURCE_CARRIER);
        reminder.setLicenseType(LicenseTypes.CARRIER_LICENSE);
        reminder.setLicenseId(88L);
        reminder.setDueDate(LocalDate.of(2027, 1, 3));

        doReturn(reminder).when(service).getById(9L);
        doReturn(true).when(service).updateById(any());
        Mockito.when(carrierMapper.selectById(88L)).thenReturn(null);

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.handle(9L, 1000L, null, LocalDate.of(2028, 3, 31)));
        verify(carrierMapper, never()).updateById(any(XfCarrier.class));
    }
}
