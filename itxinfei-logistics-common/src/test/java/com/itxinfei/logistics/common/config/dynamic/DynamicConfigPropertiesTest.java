package com.itxinfei.logistics.common.config.dynamic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 动态参数配置属性单测：dev 默认值与 setter 覆盖。
 */
@DisplayName("动态配置属性")
class DynamicConfigPropertiesTest {

    @Test
    @DisplayName("默认值：内置 dev 密钥 + 30s TTL")
    void testDefaults() {
        DynamicConfigProperties props = new DynamicConfigProperties();
        assertEquals("xinfei-dev-config-crypto-key-20261011", props.getCryptoKey());
        assertEquals(30L, props.getCacheTtlSeconds());
    }

    @Test
    @DisplayName("setter 覆盖后 getter 读回")
    void testSetters() {
        DynamicConfigProperties props = new DynamicConfigProperties();
        props.setCryptoKey("prod-key-overridden");
        props.setCacheTtlSeconds(60L);
        assertEquals("prod-key-overridden", props.getCryptoKey());
        assertEquals(60L, props.getCacheTtlSeconds());
    }
}
