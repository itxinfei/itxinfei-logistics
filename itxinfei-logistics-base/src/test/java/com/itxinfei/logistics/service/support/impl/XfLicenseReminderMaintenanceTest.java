package com.itxinfei.logistics.service.support.impl;

import com.itxinfei.logistics.common.enums.LicenseTypes;
import com.itxinfei.logistics.entity.support.XfLicenseReminder;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * CMP-03：维保/保险到期纳入提醒扫描 + 登记新到期日回写 next_date。
 *
 * <p>不依赖 Spring / 数据库：spy 服务实例，反射注入桩 mapper 与固定业务时钟。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("CMP-03 维保/保险到期提醒")
class XfLicenseReminderMaintenanceTest {

    /** 基准日 2026-12-20（东八区） */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T02:00:00Z"), ZoneOffset.ofHours(8));

    private static final List<Integer> THRESHOLDS = List.of(30, 15, 7);

    private XfLicenseReminderServiceImpl service;
    private XfTruckMaintenanceMapper maintenanceMapper;

    @BeforeEach
    void setUp() throws Exception {
        service = Mockito.spy(new XfLicenseReminderServiceImpl());
        maintenanceMapper = Mockito.mock(XfTruckMaintenanceMapper.class);

        XfTruckLicenseMapper truckLicenseMapper = Mockito.mock(XfTruckLicenseMapper.class);
        XfTruckDriverLicenseMapper driverLicenseMapper = Mockito.mock(XfTruckDriverLicenseMapper.class);
        XfTruckMapper truckMapper = Mockito.mock(XfTruckMapper.class);
        com.itxinfei.logistics.mapper.carrier.XfCarrierMapper carrierMapper =
                Mockito.mock(com.itxinfei.logistics.mapper.carrier.XfCarrierMapper.class);
        Mockito.when(truckLicenseMapper.selectAllForScan()).thenReturn(List.of());
        Mockito.when(driverLicenseMapper.selectAllForScan()).thenReturn(List.of());
        Mockito.when(truckMapper.selectIdAndPlateAll()).thenReturn(List.of());
        Mockito.when(carrierMapper.selectAllForScan()).thenReturn(List.of());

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

    private XfTruckMaintenance record(int type, LocalDate nextDate) {
        XfTruckMaintenance r = new XfTruckMaintenance();
        r.setId(77L);
        r.setTenantId(1L);
        r.setTruckId(100L);
        r.setType(type);
        r.setItem(type == 1 ? "二级保养" : "交强险");
        r.setRecordDate(LocalDate.of(2026, 6, 1));
        r.setNextDate(nextDate);
        return r;
    }

    private List<XfLicenseReminder> scanOnce(XfTruckMaintenance... records) {
        Mockito.when(maintenanceMapper.selectAllForScan()).thenReturn(List.of(records));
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
    @DisplayName("维保 15 天内到期 → 来源 3 + 类型「维保到期」")
    void maintenanceDueSaved() {
        List<XfLicenseReminder> saved = scanOnce(record(1, LocalDate.of(2027, 1, 3)));

        assertEquals(1, saved.size());
        assertEquals(LicenseTypes.SOURCE_MAINTENANCE, saved.get(0).getSourceType());
        assertEquals(LicenseTypes.MAINTENANCE_DUE, saved.get(0).getLicenseType());
        assertEquals(77L, saved.get(0).getLicenseId());
        assertEquals(100L, saved.get(0).getOwnerId());
        assertEquals(15, saved.get(0).getLevel());
    }

    @Test
    @DisplayName("保险 7 天内到期 → 来源 4 + 类型「保险到期」")
    void insuranceDueSaved() {
        List<XfLicenseReminder> saved = scanOnce(record(2, LocalDate.of(2026, 12, 25)));

        assertEquals(1, saved.size());
        assertEquals(LicenseTypes.SOURCE_INSURANCE, saved.get(0).getSourceType());
        assertEquals(LicenseTypes.INSURANCE_DUE, saved.get(0).getLicenseType());
        assertEquals(7, saved.get(0).getLevel());
    }

    @Test
    @DisplayName("违章记录与超阈值到期日不产生提醒")
    void noReminderForViolationOrFarDueDate() {
        List<XfLicenseReminder> saved = scanOnce(
                record(3, LocalDate.of(2026, 12, 25)),
                record(1, LocalDate.of(2027, 6, 30)));

        assertTrue(saved.isEmpty());
        verify(service, never()).save(any());
    }

    @Test
    @DisplayName("处理维保提醒登记新到期日 → 回写 base_truck_maintenance.next_date")
    void handleWritesBackMaintenanceNextDate() {
        XfLicenseReminder reminder = new XfLicenseReminder();
        reminder.setId(9L);
        reminder.setTenantId(1L);
        reminder.setSourceType(LicenseTypes.SOURCE_MAINTENANCE);
        reminder.setLicenseType(LicenseTypes.MAINTENANCE_DUE);
        reminder.setLicenseId(77L);
        reminder.setOwnerId(100L);
        reminder.setDueDate(LocalDate.of(2026, 12, 25));
        reminder.setLevel(7);

        doReturn(reminder).when(service).getById(9L);
        doReturn(true).when(service).updateById(any());
        Mockito.when(maintenanceMapper.selectById(77L)).thenReturn(record(1, LocalDate.of(2026, 12, 25)));
        ArgumentCaptor<XfTruckMaintenance> captor = ArgumentCaptor.forClass(XfTruckMaintenance.class);

        service.handle(9L, 1000L, null, LocalDate.of(2027, 6, 25));

        verify(maintenanceMapper).updateById(captor.capture());
        assertEquals(LocalDate.of(2027, 6, 25), captor.getValue().getNextDate());
    }

    @Test
    @DisplayName("来源与登记记录类型不符 → 拒绝回写，不误改违章/保险记录")
    void rejectsTypeMismatch() {
        XfLicenseReminder reminder = new XfLicenseReminder();
        reminder.setId(9L);
        reminder.setTenantId(1L);
        reminder.setSourceType(LicenseTypes.SOURCE_INSURANCE);
        reminder.setLicenseType(LicenseTypes.INSURANCE_DUE);
        reminder.setLicenseId(77L);

        doReturn(reminder).when(service).getById(9L);
        Mockito.when(maintenanceMapper.selectById(77L)).thenReturn(record(1, LocalDate.of(2026, 12, 25)));

        assertThrows(IllegalArgumentException.class,
                () -> service.handle(9L, 1000L, null, LocalDate.of(2027, 6, 25)));
        verify(maintenanceMapper, never()).updateById(any(XfTruckMaintenance.class));
    }

    @Test
    @DisplayName("登记记录已删除/不存在 → 拒绝回写")
    void rejectsMissingRecord() {
        XfLicenseReminder reminder = new XfLicenseReminder();
        reminder.setId(9L);
        reminder.setTenantId(1L);
        reminder.setSourceType(LicenseTypes.SOURCE_MAINTENANCE);
        reminder.setLicenseType(LicenseTypes.MAINTENANCE_DUE);
        reminder.setLicenseId(77L);

        doReturn(reminder).when(service).getById(9L);
        Mockito.when(maintenanceMapper.selectById(77L)).thenReturn(null);

        assertThrows(IllegalArgumentException.class,
                () -> service.handle(9L, 1000L, null, LocalDate.of(2027, 6, 25)));
        verify(maintenanceMapper, never()).updateById(any(XfTruckMaintenance.class));
    }
}
