package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.vo.dispatch.StatusLinkageVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * CAP-02 状态联动聚合单测：正常筛选、姓名富化与上游降级。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@ExtendWith(MockitoExtension.class)
class LoadPlanStatusLinkageServiceTest {

    @Mock
    private TruckFeign truckFeign;
    @Mock
    private DriverFeign driverFeign;
    @Mock
    private UserFeign userFeign;

    @InjectMocks
    private LoadPlanStatusLinkageService service;

    @Test
    void statusLinkageFiltersFaultTrucksAndOffDutyDrivers() {
        TruckDto faultTruck = new TruckDto();
        faultTruck.setId("501");
        faultTruck.setLicensePlate("豫A·50101");
        faultTruck.setFault(1);
        TruckDto healthyTruck = new TruckDto();
        healthyTruck.setId("502");
        healthyTruck.setLicensePlate("豫A·50202");
        healthyTruck.setFault(0);
        when(truckFeign.findAll(null, null)).thenReturn(List.of(faultTruck, healthyTruck));

        TruckDriverDto offDuty = new TruckDriverDto();
        offDuty.setId("9111");
        offDuty.setUserId("1001");
        offDuty.setDutyStatus(0);
        TruckDriverDto onDuty = new TruckDriverDto();
        onDuty.setId("9112");
        onDuty.setUserId("1002");
        onDuty.setDutyStatus(1);
        when(driverFeign.findAll(null)).thenReturn(List.of(offDuty, onDuty));

        UserDTO user = new UserDTO();
        user.setId(1001L);
        user.setName("张师傅");
        when(userFeign.list(List.of(1001L), null, null, null)).thenReturn(List.of(user));

        StatusLinkageVO result = service.statusLinkage();
        assertEquals(1, result.getFaultTrucks().size());
        assertEquals("501", result.getFaultTrucks().get(0).getId());
        assertEquals("豫A·50101", result.getFaultTrucks().get(0).getName());
        assertEquals(1, result.getOffDutyDrivers().size());
        assertEquals("9111", result.getOffDutyDrivers().get(0).getId());
        assertEquals("张师傅", result.getOffDutyDrivers().get(0).getName());
    }

    @Test
    void statusLinkageDegradesWhenUpstreamFails() {
        when(truckFeign.findAll(null, null)).thenThrow(new RuntimeException("base unavailable"));
        when(driverFeign.findAll(null)).thenThrow(new RuntimeException("base unavailable"));

        StatusLinkageVO result = service.statusLinkage();
        assertTrue(result.getFaultTrucks().isEmpty());
        assertTrue(result.getOffDutyDrivers().isEmpty());
    }

    @Test
    void statusLinkageFallsBackToDriverIdWhenUserLookupFails() {
        when(truckFeign.findAll(null, null)).thenReturn(List.of());
        TruckDriverDto offDuty = new TruckDriverDto();
        offDuty.setId("9111");
        offDuty.setUserId("1001");
        offDuty.setDutyStatus(0);
        when(driverFeign.findAll(null)).thenReturn(List.of(offDuty));
        when(userFeign.list(any(), any(), any(), any())).thenThrow(new RuntimeException("auth unavailable"));

        StatusLinkageVO result = service.statusLinkage();
        assertEquals(1, result.getOffDutyDrivers().size());
        assertEquals("司机 #9111", result.getOffDutyDrivers().get(0).getName());
    }
}
