package com.itxinfei.logistics.common.satoken;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SaSession 业务身份键名单测：跨服务共享契约常量不可漂移。
 */
@DisplayName("SaSession 身份键名")
class SaSessionAuthKeysTest {

    @Test
    @DisplayName("七个会话键名与超管/全权限口径")
    void keyNames() {
        assertEquals("tenantId", SaSessionAuthKeys.TENANT_ID);
        assertEquals("roles", SaSessionAuthKeys.ROLES);
        assertEquals("perms", SaSessionAuthKeys.PERMS);
        assertEquals("account", SaSessionAuthKeys.ACCOUNT);
        assertEquals("name", SaSessionAuthKeys.NAME);
        assertEquals("orgId", SaSessionAuthKeys.ORG_ID);
        assertEquals("ADMIN", SaSessionAuthKeys.SUPER_ROLE);
        assertEquals("*", SaSessionAuthKeys.ALL_PERMISSION);
    }
}
