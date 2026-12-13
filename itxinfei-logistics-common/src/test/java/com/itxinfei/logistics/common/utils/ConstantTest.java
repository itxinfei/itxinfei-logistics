package com.itxinfei.logistics.common.utils;

import com.itxinfei.logistics.common.utils.Constant.CloudService;
import com.itxinfei.logistics.common.utils.Constant.MenuType;
import com.itxinfei.logistics.common.utils.Constant.ScheduleStatus;
import com.itxinfei.logistics.common.utils.Constant.TransportTripsPeriod;
import com.itxinfei.logistics.common.utils.Constant.UserStation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 常量与枚举单测：固定常量值、各枚举取值、按编码查找（命中/未命中/null）。
 */
@DisplayName("常量与枚举")
class ConstantTest {

    @Test
    @DisplayName("分页/状态固定常量值")
    void testScalarConstants() {
        assertEquals(1, Constant.SUPER_ADMIN);
        assertEquals("page", Constant.PAGE);
        assertEquals("limit", Constant.LIMIT);
        assertEquals("sidx", Constant.ORDER_FIELD);
        assertEquals("asc", Constant.ASC);
        assertEquals(Integer.valueOf(1), Constant.DATA_DEFAULT_STATUS);
        assertEquals(Integer.valueOf(0), Constant.DATA_DISABLE_STATUS);
        assertEquals("yyyy-MM-dd HH:mm:ss", Constant.STAND_DATE_TIME_FORMAT);
    }

    @Test
    @DisplayName("菜单类型/任务状态/云服务商取值映射")
    void testSimpleEnums() {
        assertEquals(0, MenuType.CATALOG.getValue());
        assertEquals(1, MenuType.MENU.getValue());
        assertEquals(2, MenuType.BUTTON.getValue());

        assertEquals(0, ScheduleStatus.NORMAL.getValue());
        assertEquals(1, ScheduleStatus.PAUSE.getValue());

        assertEquals(1, CloudService.QINIU.getValue());
        assertEquals(2, CloudService.ALIYUN.getValue());
        assertEquals(3, CloudService.QCLOUD.getValue());
    }

    @Test
    @DisplayName("客户端角色编码 UserStation：COURIER=2 / DRIVER=3，getEnumByStation 命中与未命中")
    void testUserStationLookup() {
        assertEquals(UserStation.PERSONNEL, UserStation.getEnumByStation(1));
        assertEquals(UserStation.COURIER, UserStation.getEnumByStation(2));
        assertEquals(UserStation.DRIVER, UserStation.getEnumByStation(3));
        assertNull(UserStation.getEnumByStation(99));
        assertNull(UserStation.getEnumByStation(null));
    }

    @Test
    @DisplayName("车次周期 TransportTripsPeriod：getEnumByPeriod 命中与未命中")
    void testPeriodLookup() {
        assertEquals(TransportTripsPeriod.DAY, TransportTripsPeriod.getEnumByPeriod(1));
        assertEquals(TransportTripsPeriod.WEEK, TransportTripsPeriod.getEnumByPeriod(2));
        assertEquals(TransportTripsPeriod.MONTH, TransportTripsPeriod.getEnumByPeriod(3));
        assertEquals("周", TransportTripsPeriod.WEEK.getName());
        assertNull(TransportTripsPeriod.getEnumByPeriod(0));
        assertNull(TransportTripsPeriod.getEnumByPeriod(null));
    }
}
