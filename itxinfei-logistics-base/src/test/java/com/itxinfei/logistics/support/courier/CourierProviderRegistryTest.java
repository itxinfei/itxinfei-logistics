package com.itxinfei.logistics.support.courier;

import com.itxinfei.logistics.config.CourierProviderProperties;
import com.itxinfei.logistics.support.courier.courier100.Courier100Client;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * 渠道路由（111《111》§SPEC-4「渠道切换可配置」）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
class CourierProviderRegistryTest {

    private final LocalRenderCourierProvider local = new LocalRenderCourierProvider();

    @Test
    @DisplayName("承运商命中映射 → 用映射的渠道")
    void resolveHit() {
        CourierProviderProperties props = new CourierProviderProperties();
        props.getRouting().put("SF", Courier100Adapter.CODE);
        CourierProviderRegistry registry = new CourierProviderRegistry(
                List.of(local, new Courier100Adapter(props, mock(Courier100Client.class))), props);

        assertEquals(Courier100Adapter.CODE, registry.resolve("SF").code());
        // 承运商 code 小写也要命中（配置大小写不敏感）
        assertEquals(Courier100Adapter.CODE, registry.resolve("sf").code());
    }

    @Test
    @DisplayName("承运商没配映射 → 走默认渠道（本地渲染）")
    void resolveDefault() {
        CourierProviderProperties props = new CourierProviderProperties();
        CourierProviderRegistry registry = new CourierProviderRegistry(List.of(local, new Courier100Adapter(props, mock(Courier100Client.class))), props);

        assertEquals(LocalRenderCourierProvider.CODE, registry.resolve("YTO").code());
        assertEquals(LocalRenderCourierProvider.CODE, registry.resolve(null).code());
    }

    @Test
    @DisplayName("映射到未注册渠道 → 回落本地渲染，面单照出")
    void resolveUnregisteredFallsBack() {
        CourierProviderProperties props = new CourierProviderProperties();
        props.getRouting().put("SF", "CAINIAO");
        CourierProviderRegistry registry = new CourierProviderRegistry(List.of(local, new Courier100Adapter(props, mock(Courier100Client.class))), props);

        assertEquals(LocalRenderCourierProvider.CODE, registry.resolve("SF").code());
    }

    @Test
    @DisplayName("重复 code 直接启动失败")
    void duplicateCodeRejected() {
        CourierProviderProperties props = new CourierProviderProperties();
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new CourierProviderRegistry(List.of(local, stub("LOCAL_RENDER")), props));
        assertEquals(true, ex.getMessage().contains("重复"));
    }

    @Test
    @DisplayName("缺本地渲染渠道直接启动失败（否则面单无兜底）")
    void missingLocalRejected() {
        CourierProviderProperties props = new CourierProviderProperties();
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new CourierProviderRegistry(List.of(stub("OTHER")), props));
        assertEquals(true, ex.getMessage().contains("本地渲染"));
    }

    private CourierProvider stub(String code) {
        return new CourierProvider() {
            @Override
            public String code() {
                return code;
            }

            @Override
            public WaybillCreateResult createWaybill(WaybillCreateRequest request) {
                return WaybillCreateResult.fail(code, "stub");
            }
        };
    }
}
