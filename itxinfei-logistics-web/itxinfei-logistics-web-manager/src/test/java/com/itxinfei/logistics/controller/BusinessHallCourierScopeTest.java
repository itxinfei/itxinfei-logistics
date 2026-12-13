package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.user.CourierScopeFeign;
import com.itxinfei.logistics.vo.base.AreaSimpleVo;
import com.itxinfei.logistics.vo.base.businessHall.CourierScopeVo;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * BASE-04 快递员业务范围保存单测。
 *
 * <p>与机构侧同口径：逆地理判空、跨区域拒绝、空数组清空、保存失败回滚旧范围。</p>
 */
@ExtendWith(MockitoExtension.class)
class BusinessHallCourierScopeTest {

    private static final String USER_ID = "9001";

    @Mock
    private GeoClient geoClient;
    @Mock
    private AreaFeign areaFeign;
    @Mock
    private CourierScopeFeign courierScopeFeign;

    @InjectMocks
    private BusinessHallController controller;

    private Map<String, Object> point(String lng, String lat) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lng", lng);
        m.put("lat", lat);
        return m;
    }

    private CourierScopeVo vo(List<List<Map>> mutiPoints) {
        CourierScopeVo vo = new CourierScopeVo();
        SysUserVo courier = new SysUserVo();
        courier.setUserId(USER_ID);
        vo.setCourier(courier);
        AreaSimpleVo area = new AreaSimpleVo();
        area.setMutiPoints(mutiPoints);
        vo.setAreas(List.of(area));
        return vo;
    }

    /** areas 为空的请求＝清空范围 */
    private CourierScopeVo emptyVo() {
        CourierScopeVo vo = new CourierScopeVo();
        SysUserVo courier = new SysUserVo();
        courier.setUserId(USER_ID);
        vo.setCourier(courier);
        vo.setAreas(List.of());
        return vo;
    }

    private void mockGeoOk() {
        when(geoClient.reverseGeocode(any())).thenReturn(Map.of("adcode", "420100"));
        AreaDTO area = new AreaDTO();
        area.setId(1001L);
        area.setName("江岸区");
        when(areaFeign.getByCode("420100000000")).thenReturn(area);
    }

    @Test
    @DisplayName("正常保存：回填区域，先删后存，入参带快递员 userId")
    void saveHappyPath() {
        mockGeoOk();
        when(courierScopeFeign.findAllCourierScope(null, USER_ID)).thenReturn(List.of());

        Result result = controller.saveCourierScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(0), result.get("code"));
        ArgumentCaptor<CourierScopeDto> del = ArgumentCaptor.forClass(CourierScopeDto.class);
        verify(courierScopeFeign).deleteCourierScope(del.capture());
        assertEquals(USER_ID, del.getValue().getUserId());

        ArgumentCaptor<List<CourierScopeDto>> saved = ArgumentCaptor.forClass(List.class);
        verify(courierScopeFeign).batchSaveCourierScope(saved.capture());
        assertEquals(1, saved.getValue().size());
        assertEquals(USER_ID, saved.getValue().get(0).getUserId());
        assertEquals("1001", saved.getValue().get(0).getAreaId());
    }

    @Test
    @DisplayName("地图服务返回 null：报错且不触发删除/保存")
    void saveRejectWhenReverseGeocodeNull() {
        when(geoClient.reverseGeocode(any())).thenReturn(null);

        Result result = controller.saveCourierScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(5000), result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("地图服务返回为空"));
        verify(courierScopeFeign, never()).deleteCourierScope(any());
        verify(courierScopeFeign, never()).batchSaveCourierScope(anyList());
    }

    @Test
    @DisplayName("空数组＝清空：只删不存")
    void saveEmptyClearsScope() {
        Result result = controller.saveCourierScope(emptyVo());

        assertEquals(Integer.valueOf(0), result.get("code"));
        verify(courierScopeFeign).deleteCourierScope(any());
        verify(courierScopeFeign, never()).batchSaveCourierScope(anyList());
    }

    @Test
    @DisplayName("保存失败回滚：batchSave 抛错时写回旧范围")
    void saveFailureRollsBackOldScope() {
        mockGeoOk();
        CourierScopeDto old = new CourierScopeDto();
        old.setUserId(USER_ID);
        old.setAreaId("1001");
        when(courierScopeFeign.findAllCourierScope(null, USER_ID)).thenReturn(List.of(old));
        when(courierScopeFeign.batchSaveCourierScope(anyList()))
                .thenThrow(new RuntimeException("remote down"));

        Result result = controller.saveCourierScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(5000), result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("范围保存失败"));
        ArgumentCaptor<List<CourierScopeDto>> rollback = ArgumentCaptor.forClass(List.class);
        verify(courierScopeFeign, times(2)).batchSaveCourierScope(rollback.capture());
        assertEquals("1001", rollback.getAllValues().get(1).get(0).getAreaId());
    }
}
