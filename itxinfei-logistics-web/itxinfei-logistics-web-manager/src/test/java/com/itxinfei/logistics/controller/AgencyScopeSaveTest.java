package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.vo.base.AreaSimpleVo;
import com.itxinfei.logistics.vo.base.angency.AgencyScopeVo;
import com.itxinfei.logistics.vo.base.angency.AgencyVo;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * BASE-04 机构业务范围保存单测。
 *
 * <p>锁死本轮修复的口径：① 逆地理/区划服务返回 null 必须判空报错，禁止 NPE 与 id="null" 脏数据落库；
 * ② areas 空数组＝清空该机构范围（全量覆盖契约）；③ 保存失败必须用旧数据回滚，避免「删了旧的、新的没存上」；
 * ④ 跨行政区围栏必须拒绝。</p>
 */
@ExtendWith(MockitoExtension.class)
class AgencyScopeSaveTest {

    private static final String AGENCY_ID = "501";

    @Mock
    private GeoClient geoClient;
    @Mock
    private AreaFeign areaFeign;
    @Mock
    private AgencyScopeFeign agencyScopeFeign;

    @InjectMocks
    private ManagerAgencyController controller;

    /** 单点环：lng/lat 用字符串，与 getPoint 取法一致 */
    private Map<String, Object> point(String lng, String lat) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lng", lng);
        m.put("lat", lat);
        return m;
    }

    private AgencyScopeVo vo(List<List<Map>> mutiPoints) {
        AgencyScopeVo vo = new AgencyScopeVo();
        AgencyVo agency = new AgencyVo();
        agency.setId(AGENCY_ID);
        vo.setAgency(agency);
        AreaSimpleVo area = new AreaSimpleVo();
        area.setMutiPoints(mutiPoints);
        vo.setAreas(List.of(area));
        return vo;
    }

    /** areas 为空的请求＝清空范围 */
    private AgencyScopeVo emptyVo() {
        AgencyScopeVo vo = new AgencyScopeVo();
        AgencyVo agency = new AgencyVo();
        agency.setId(AGENCY_ID);
        vo.setAgency(agency);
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
    @DisplayName("正常保存：逆地理回填区域，先删后存，入参带机构与区域 id")
    void saveHappyPath() {
        mockGeoOk();
        when(agencyScopeFeign.findAllAgencyScope(null, AGENCY_ID, null, null))
                .thenReturn(List.of());

        Result result = controller.saveScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(0), result.get("code"));
        ArgumentCaptor<AgencyScopeDto> del = ArgumentCaptor.forClass(AgencyScopeDto.class);
        verify(agencyScopeFeign).deleteAgencyScope(del.capture());
        assertEquals(AGENCY_ID, del.getValue().getAgencyId());

        ArgumentCaptor<List<AgencyScopeDto>> saved = ArgumentCaptor.forClass(List.class);
        verify(agencyScopeFeign).batchSaveAgencyScope(saved.capture());
        assertEquals(1, saved.getValue().size());
        assertEquals(AGENCY_ID, saved.getValue().get(0).getAgencyId());
        assertEquals("1001", saved.getValue().get(0).getAreaId());
    }

    @Test
    @DisplayName("地图服务返回 null：报「地图服务返回为空」，不得触发删除与保存")
    void saveRejectWhenReverseGeocodeNull() {
        when(geoClient.reverseGeocode(any())).thenReturn(null);

        Result result = controller.saveScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(5000), result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("地图服务返回为空"));
        verify(agencyScopeFeign, never()).deleteAgencyScope(any());
        verify(agencyScopeFeign, never()).batchSaveAgencyScope(anyList());
    }

    @Test
    @DisplayName("区划编码查不到行政区域：报错，不落 id=null 脏数据")
    void saveRejectWhenAreaNotFound() {
        when(geoClient.reverseGeocode(any())).thenReturn(Map.of("adcode", "999999"));
        when(areaFeign.getByCode("999999000000")).thenReturn(null);

        Result result = controller.saveScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(5000), result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("未找到行政区域"));
        verify(agencyScopeFeign, never()).deleteAgencyScope(any());
        verify(agencyScopeFeign, never()).batchSaveAgencyScope(anyList());
    }

    @Test
    @DisplayName("跨区域围栏：第二点落入别的行政区即拒绝")
    void saveRejectCrossArea() {
        when(geoClient.reverseGeocode(any())).thenAnswer(inv -> {
            String p = inv.getArgument(0);
            return Map.of("adcode", p.startsWith("114") ? "420100" : "420200");
        });
        // 首点也会查区域表，需给出非 null，否则错误会停在「未找到行政区域」
        AreaDTO area = new AreaDTO();
        area.setId(1001L);
        area.setName("江岸区");
        when(areaFeign.getByCode(any())).thenReturn(area);

        Result result = controller.saveScope(
                vo(List.of(List.of(point("114.3", "30.6"), point("115.3", "31.6")))));

        assertEquals(Integer.valueOf(5000), result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("一个区域内"));
        verify(agencyScopeFeign, never()).deleteAgencyScope(any());
    }

    @Test
    @DisplayName("空数组＝清空：只删不存，且删除后仍返回成功")
    void saveEmptyClearsScope() {
        Result result = controller.saveScope(emptyVo());

        assertEquals(Integer.valueOf(0), result.get("code"));
        verify(agencyScopeFeign).deleteAgencyScope(any());
        verify(agencyScopeFeign, never()).batchSaveAgencyScope(anyList());
    }

    @Test
    @DisplayName("保存失败回滚：batchSave 抛错时把旧范围写回，并返回失败")
    void saveFailureRollsBackOldScope() {
        mockGeoOk();
        AgencyScopeDto old = new AgencyScopeDto();
        old.setAgencyId(AGENCY_ID);
        old.setAreaId("1001");
        when(agencyScopeFeign.findAllAgencyScope(null, AGENCY_ID, null, null))
                .thenReturn(List.of(old));
        when(agencyScopeFeign.batchSaveAgencyScope(anyList()))
                .thenThrow(new RuntimeException("remote down"));

        Result result = controller.saveScope(vo(List.of(List.of(point("114.3", "30.6")))));

        assertEquals(Integer.valueOf(5000), result.get("code"));
        assertTrue(String.valueOf(result.get("msg")).contains("范围保存失败"));
        // 第一次是保存新范围（抛错），第二次是回滚旧范围
        verify(agencyScopeFeign, times(2)).batchSaveAgencyScope(anyList());
        ArgumentCaptor<List<AgencyScopeDto>> rollback = ArgumentCaptor.forClass(List.class);
        verify(agencyScopeFeign, times(2)).batchSaveAgencyScope(rollback.capture());
        assertEquals("1001", rollback.getAllValues().get(1).get(0).getAreaId());
    }
}
