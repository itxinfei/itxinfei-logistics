package com.itxinfei.logistics.common.config.dynamic;

import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 百度 AK 动态桥单测：构造即把 supplier/evict 接到 BaiduGeoClient 静态读取链。
 */
@DisplayName("百度 AK 动态桥")
class BaiduAkBridgeTest {

    @AfterEach
    void cleanup() {
        BaiduGeoClient.setAkReader(null, null);
        System.clearProperty(BaiduAkBridge.CONFIG_KEY_BAIDU_AK);
    }

    private static String currentAk() throws Exception {
        Method m = BaiduGeoClient.class.getDeclaredMethod("currentAk");
        m.setAccessible(true);
        return (String) m.invoke(null);
    }

    @Test
    @DisplayName("单参构造：AK 读取走注入的 supplier")
    void testSingleArgConstructor() throws Exception {
        new BaiduAkBridge(() -> "AK-FROM-SUPPLIER");
        assertEquals("AK-FROM-SUPPLIER", currentAk());
    }

    @Test
    @DisplayName("双参构造：supplier 与 evict 一并注入")
    void testEvictWired() throws Exception {
        AtomicReference<String> evicted = new AtomicReference<>();
        new BaiduAkBridge(() -> "AK-X", evicted::set);
        assertEquals("AK-X", currentAk());
        // evict 消费者经静态字段装配，这里取出并触发一次，验证接线正确。
        var field = BaiduGeoClient.class.getDeclaredField("akEvict");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.function.Consumer<String> wired = (java.util.function.Consumer<String>) field.get(null);
        wired.accept(BaiduAkBridge.CONFIG_KEY_BAIDU_AK);
        assertEquals(BaiduAkBridge.CONFIG_KEY_BAIDU_AK, evicted.get());
    }
}
