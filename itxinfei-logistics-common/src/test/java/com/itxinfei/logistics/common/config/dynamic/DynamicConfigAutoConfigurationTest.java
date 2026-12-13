package com.itxinfei.logistics.common.config.dynamic;

import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 动态配置自动装配单测：三个 Bean 的装配口径。
 *
 * <p>无 DataSource 时 DynamicConfigService 退化为纯 Environment 读取（网关场景）。</p>
 */
@DisplayName("动态配置自动装配")
class DynamicConfigAutoConfigurationTest {

    private final DynamicConfigAutoConfiguration configuration = new DynamicConfigAutoConfiguration();

    @AfterEach
    void cleanup() {
        BaiduGeoClient.setAkReader(null, null);
    }

    @Test
    @DisplayName("configCrypto 取 properties.cryptoKey")
    void configCryptoBean() {
        DynamicConfigProperties properties = new DynamicConfigProperties();
        properties.setCryptoKey("unit-key");
        ConfigCrypto crypto = configuration.configCrypto(properties);
        assertNotNull(crypto);
        // 同一 master key 加密结果可解密，说明密钥确实被采用
        assertEquals("v", crypto.decrypt(crypto.encrypt("v")));
    }

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("dynamicConfigService：无 DataSource 时回落 Environment")
    void dynamicConfigServiceFallsBackToEnvironment() {
        ObjectProvider<DataSource> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        MockEnvironment environment = new MockEnvironment()
                .withProperty("unit.key", "from-env");

        DynamicConfigProperties properties = new DynamicConfigProperties();
        DynamicConfigService service = configuration.dynamicConfigService(
                provider, environment, new ConfigCrypto("unit-key"), properties);

        assertNotNull(service);
        assertEquals("from-env", service.get("unit.key"));
        assertEquals("default", service.get("missing.key", "default"));
    }

    @Test
    @DisplayName("baiduAkBridge：有 DynamicConfigService 时 AK 走参数库、失败可 evict")
    void baiduAkBridgeWiring() throws Exception {
        DynamicConfigService service = mock(DynamicConfigService.class);
        when(service.get(BaiduAkBridge.CONFIG_KEY_BAIDU_AK, "")).thenReturn("AK-FROM-DB");

        @SuppressWarnings("unchecked")
        ObjectProvider<DynamicConfigService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(service);

        configuration.baiduAkBridge(provider);

        var supplierField = BaiduGeoClient.class.getDeclaredField("akReader");
        supplierField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.function.Supplier<String> supplier =
                (java.util.function.Supplier<String>) supplierField.get(null);
        assertEquals("AK-FROM-DB", supplier.get());

        var evictField = BaiduGeoClient.class.getDeclaredField("akEvict");
        evictField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.function.Consumer<String> evict =
                (java.util.function.Consumer<String>) evictField.get(null);
        evict.accept(BaiduAkBridge.CONFIG_KEY_BAIDU_AK);
        org.mockito.Mockito.verify(service).evict(BaiduAkBridge.CONFIG_KEY_BAIDU_AK);
    }
}
