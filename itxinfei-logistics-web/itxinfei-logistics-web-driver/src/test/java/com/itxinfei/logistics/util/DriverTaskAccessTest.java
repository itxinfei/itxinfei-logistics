package com.itxinfei.logistics.util;

import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.feign.DriverJobFeign;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link DriverTaskAccess} 归属校验单测（C4 Step 2.4）：本人任务放行、他人/判定不了拒绝、空任务放行。
 *
 * <p>上下文注入与 {@code DriverLoadPlanControllerTest} 同风格：真实 {@code RequestContextHolder}
 * + {@code MockHttpServletRequest} 写 {@code userid} 头，不依赖 mockito-inline 静态 mock。</p>
 */
class DriverTaskAccessTest {

    private static final String USER_ID = "9001";

    private DriverJobFeign driverJobFeign;
    private DriverTaskAccess driverTaskAccess;

    @BeforeEach
    public void setUp() {
        driverJobFeign = mock(DriverJobFeign.class);
        driverTaskAccess = new DriverTaskAccess(driverJobFeign);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", USER_ID);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    public void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static DriverJobDTO job(Long driverId) {
        DriverJobDTO dto = new DriverJobDTO();
        dto.setDriverId(driverId);
        return dto;
    }

    @Test
    @DisplayName("本人作业单覆盖的运输任务：放行")
    public void checkTaskOwned_sameDriver_passes() {
        when(driverJobFeign.findAllByTaskTransportIds(Collections.singletonList(10L)))
                .thenReturn(List.of(job(9001L)));

        assertDoesNotThrow(() -> driverTaskAccess.checkTaskOwned("10"));
    }

    @Test
    @DisplayName("作业单属于他人：403，文案统一")
    public void checkTaskOwned_otherDriver_throws403() {
        when(driverJobFeign.findAllByTaskTransportIds(Collections.singletonList(10L)))
                .thenReturn(List.of(job(8002L)));

        XfException e = assertThrows(XfException.class, () -> driverTaskAccess.checkTaskOwned("10"));
        assertEquals(403, e.getCode());
        assertEquals(DriverTaskAccess.DENY_MSG, e.getMsg());
    }

    @Test
    @DisplayName("查不到作业单：fail-close，403（无法判定归属从严拒绝）")
    public void checkTaskOwned_noJob_throws403() {
        when(driverJobFeign.findAllByTaskTransportIds(Collections.singletonList(10L)))
                .thenReturn(Collections.emptyList());

        XfException e = assertThrows(XfException.class, () -> driverTaskAccess.checkTaskOwned("10"));
        assertEquals(403, e.getCode());
    }

    @Test
    @DisplayName("transportTaskId 为空：无归属资源，放行")
    public void checkTaskOwned_blankTaskId_passes() {
        assertDoesNotThrow(() -> driverTaskAccess.checkTaskOwned(" "));
    }

    @Test
    @DisplayName("非法 transportTaskId：按判定不了归属处理，403")
    public void checkTaskOwned_invalidTaskId_throws403() {
        XfException e = assertThrows(XfException.class, () -> driverTaskAccess.checkTaskOwned("not-a-number"));
        assertEquals(403, e.getCode());
    }
}
