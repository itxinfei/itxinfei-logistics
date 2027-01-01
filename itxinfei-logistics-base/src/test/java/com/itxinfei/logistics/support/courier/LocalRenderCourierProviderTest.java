package com.itxinfei.logistics.support.courier;

import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地渲染渠道：面单号取值口径（111《111》§SPEC-2.1 兜底行为）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
class LocalRenderCourierProviderTest {

    private final LocalRenderCourierProvider provider = new LocalRenderCourierProvider();

    @Test
    @DisplayName("有运输单号优先用运输单号")
    void preferTransportOrderNo() {
        WaybillCreateRequest req = new WaybillCreateRequest();
        req.setOrderNo("SO20261230001");
        req.setTransportOrderNo("TO20261230001");

        WaybillCreateResult r = provider.createWaybill(req);

        assertTrue(r.isSuccess());
        assertEquals("TO20261230001", r.getWaybillNo());
        assertEquals(LocalRenderCourierProvider.CODE, r.getProviderCode());
    }

    @Test
    @DisplayName("没有运输单号退用订单号")
    void fallbackToOrderNo() {
        WaybillCreateRequest req = new WaybillCreateRequest();
        req.setOrderNo("SO20261230002");

        assertEquals("SO20261230002", provider.createWaybill(req).getWaybillNo());
    }

    @Test
    @DisplayName("两个都没有 → 显式失败，不返回空单号冒充成功")
    void blankNumbersFail() {
        WaybillCreateResult r = provider.createWaybill(new WaybillCreateRequest());

        assertFalse(r.isSuccess());
        assertEquals(false, r.getWaybillNo() != null && !r.getWaybillNo().isBlank());
    }
}
