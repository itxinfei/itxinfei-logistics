package com.itxinfei.logistics.common.config.dynamic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 动态参数配置读取服务单测：Environment 回落、sys_config 直读、敏感解密、异常降级、类型转换与 evict。
 */
@DisplayName("动态配置读取服务")
class DynamicConfigServiceTest {

    private final MockEnvironment environment = new MockEnvironment();
    private final ConfigCrypto crypto = new ConfigCrypto("unit-test-master-key");

    @SuppressWarnings("unchecked")
    private ObjectProvider<DataSource> providerReturning(DataSource ds) {
        ObjectProvider<DataSource> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(ds);
        return provider;
    }

    private DataSource jdbcReturning(String value, boolean sensitive) throws Exception {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(value != null);
        if (value != null) {
            when(rs.getString("config_value")).thenReturn(value);
            when(rs.getInt("is_sensitive")).thenReturn(sensitive ? 1 : 0);
        }
        return ds;
    }

    private DynamicConfigService service(DataSource ds) {
        return new DynamicConfigService(providerReturning(ds), environment, crypto, 30L);
    }

    @Test
    @DisplayName("无 DataSource → 回落 Environment；缺失键走默认值")
    void testEnvironmentFallback() {
        DynamicConfigService svc = service(null);
        environment.setProperty("k.env", "env-value");
        assertEquals("env-value", svc.get("k.env"));
        assertEquals("default", svc.get("k.missing", "default"));
    }

    @Test
    @DisplayName("sys_config 命中普通值优先于 Environment")
    void testDbHitWins() throws Exception {
        environment.setProperty("k.db", "env-value");
        DynamicConfigService svc = service(jdbcReturning("db-value", false));
        assertEquals("db-value", svc.get("k.db"));
    }

    @Test
    @DisplayName("敏感列经 AES-GCM 解密后返回明文")
    void testSensitiveDecrypt() throws Exception {
        String cipher = crypto.encrypt("ak-secret-value");
        DynamicConfigService svc = service(jdbcReturning(cipher, true));
        assertEquals("ak-secret-value", svc.get("baidu.map.ak"));
    }

    @Test
    @DisplayName("库中无记录 → 回落 Environment")
    void testDbMissFallsBack() throws Exception {
        environment.setProperty("k.miss", "from-env");
        DynamicConfigService svc = service(jdbcReturning(null, false));
        assertEquals("from-env", svc.get("k.miss"));
    }

    @Test
    @DisplayName("数据库访问异常 → 回落 Environment，不抛出")
    void testSqlExceptionFallsBack() throws Exception {
        DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenThrow(new SQLException("connection refused"));
        environment.setProperty("k.err", "fallback");
        DynamicConfigService svc = service(ds);
        assertEquals("fallback", svc.get("k.err"));
    }

    @Test
    @DisplayName("类型转换：合法值解析；空白/非法回默认；布尔识别 true/1/yes/y")
    void testTypedGetters() {
        environment.setProperty("t.int", "42");
        environment.setProperty("t.double", "3.14");
        environment.setProperty("t.long", "99");
        environment.setProperty("t.bool.yes", "YES");
        environment.setProperty("t.badint", "abc");
        environment.setProperty("t.blank", "   ");

        DynamicConfigService svc = service(null);
        assertEquals(42, svc.getInt("t.int", 0));
        assertEquals(3.14, svc.getDouble("t.double", 0.0), 0.0001);
        assertEquals(99L, svc.getLong("t.long", 0L));
        assertTrue(svc.getBoolean("t.bool.yes", false));
        assertFalse(svc.getBoolean("t.absent", false));

        assertEquals(7, svc.getInt("t.badint", 7));
        assertEquals(1.5, svc.getDouble("t.badint", 1.5), 0.0001);
        assertEquals(2L, svc.getLong("t.badint", 2L));
        assertEquals(3, svc.getInt("t.blank", 3));
    }

    @Test
    @DisplayName("evict 后强制回源，读到更新后的库值")
    void testEvictRefreshes() throws Exception {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true);
        when(rs.getString("config_value")).thenReturn("v1").thenReturn("v2");
        when(rs.getInt("is_sensitive")).thenReturn(0);

        DynamicConfigService svc = service(ds);
        assertEquals("v1", svc.get("k.evict"));
        assertEquals("v1", svc.get("k.evict"), "TTL 内应命中缓存");
        svc.evict("k.evict");
        assertEquals("v2", svc.get("k.evict"), "evict 后应回源读新值");
    }
}
