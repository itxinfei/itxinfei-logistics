package com.itxinfei.logistics.service.support.impl;

import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CMP-03③：每车最近一条维保/保险登记的下次到期日（配载禁派装配输入）。
 *
 * <p>不依赖 Spring / 数据库：直接实例化服务并 spy {@code list} 返回排序后的登记记录，
 * 验证「每车每类型取最新登记」的取舍口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("CMP-03 维保/保险最近到期日装配口径")
class XfTruckMaintenanceLatestDueTest {

    /** 组装登记记录（record_date/id 决定「最新」排序）。 */
    private XfTruckMaintenance record(Long id, Long truckId, Integer type, LocalDate recordDate, LocalDate nextDate) {
        XfTruckMaintenance r = new XfTruckMaintenance();
        r.setId(id);
        r.setTruckId(truckId);
        r.setType(type);
        r.setRecordDate(recordDate);
        r.setNextDate(nextDate);
        return r;
    }

    private XfTruckMaintenanceServiceImpl serviceWith(List<XfTruckMaintenance> records) {
        XfTruckMaintenanceServiceImpl service = Mockito.spy(new XfTruckMaintenanceServiceImpl());
        Mockito.doReturn(records).when(service)
                .list(Mockito.any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        return service;
    }

    @Test
    @DisplayName("每车每类型只取最新登记（record_date 倒序首见）")
    void latestPerType() {
        // mapper 查询按 record_date,id 倒序返回；同车同类型首见即最新
        List<XfTruckMaintenance> records = List.of(
                record(3L, 100L, 2, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 12, 1)),   // 保险（新）
                record(2L, 100L, 1, LocalDate.of(2026, 11, 15), LocalDate.of(2027, 5, 15)),  // 维保（新）
                record(1L, 100L, 2, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)));  // 保险（旧）
        XfTruckMaintenanceServiceImpl service = serviceWith(records);

        Map<Long, Map<Integer, LocalDate>> result = service.latestDueByTruckIds(List.of(100L));
        Map<Integer, LocalDate> due = result.get(100L);
        assertEquals(LocalDate.of(2027, 12, 1), due.get(2), "保险应取最新登记");
        assertEquals(LocalDate.of(2027, 5, 15), due.get(1), "维保应取最新登记");
    }

    @Test
    @DisplayName("next_date 为空的记录不参与；无登记车辆不在结果中")
    void nullNextDateAndMissingTruck() {
        List<XfTruckMaintenance> records = List.of(
                record(1L, 200L, 1, LocalDate.of(2026, 6, 1), null),
                record(2L, 300L, 1, LocalDate.of(2026, 6, 1), LocalDate.of(2027, 6, 1)));
        XfTruckMaintenanceServiceImpl service = serviceWith(records);

        Map<Long, Map<Integer, LocalDate>> result = service.latestDueByTruckIds(List.of(200L, 300L, 999L));
        assertFalse(result.containsKey(200L), "next_date 为空的车辆不应出现在结果中");
        assertTrue(result.containsKey(300L));
        assertFalse(result.containsKey(999L), "无登记车辆不在结果中");
    }

    @Test
    @DisplayName("违章（type=3）不参与到期口径")
    void violationTypeExcluded() {
        List<XfTruckMaintenance> records = List.of(
                record(1L, 400L, 3, LocalDate.of(2026, 6, 1), LocalDate.of(2027, 6, 1)));
        XfTruckMaintenanceServiceImpl service = serviceWith(records);

        Map<Long, Map<Integer, LocalDate>> result = service.latestDueByTruckIds(List.of(400L));
        assertFalse(result.containsKey(400L), "违章记录与到期禁派无关");
    }

    @Test
    @DisplayName("空入参直接返回空 Map")
    void emptyInput() {
        XfTruckMaintenanceServiceImpl service = serviceWith(List.of());
        assertTrue(service.latestDueByTruckIds(List.of()).isEmpty());
        assertTrue(service.latestDueByTruckIds(null).isEmpty());
    }

    @Test
    @DisplayName("保险单号脱敏：长单号保留末 4 位、短单号整体打码")
    void policyNoMasked() {
        String masked = com.itxinfei.logistics.common.utils.SensitiveMasker.maskCertNo("PJIC20261200012345");
        assertFalse(masked.contains("PJIC20261200012345"), "脱敏后不得含完整明文");
        assertTrue(masked.endsWith("2345"), "长单号保留末 4 位");
        assertEquals("••••••••2345", masked);
        // 短单号（≤4 位）整体打码为 8 个掩码字符
        assertEquals("••••••••", com.itxinfei.logistics.common.utils.SensitiveMasker.maskCertNo("AB12"));
        assertNull(com.itxinfei.logistics.common.utils.SensitiveMasker.maskCertNo(null));
    }
}
