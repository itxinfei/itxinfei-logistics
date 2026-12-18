package com.itxinfei.logistics.common.satoken;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * C4 Step 1 fail-fast 守卫单测：声明端身份就必须有非空白名单，端名必须是已知值。
 */
@DisplayName("端级白名单 fail-fast 守卫")
class EndWhitelistGuardTest {

    @Test
    @DisplayName("四个端 + 非空白名单 → 通过")
    void testKnownEndsWithRolesPass() {
        for (String end : EndWhitelistGuard.KNOWN_ENDS) {
            assertDoesNotThrow(() -> EndWhitelistGuard.validate(end, "ROLE_DRIVER,ADMIN"),
                    "端 " + end + " 配置合法却应通过");
        }
    }

    @Test
    @DisplayName("缺 required-roles → 抛异常（防静默失效）")
    void testMissingRolesRejected() {
        assertThrows(IllegalStateException.class,
                () -> EndWhitelistGuard.validate("manager", null));
        assertThrows(IllegalStateException.class,
                () -> EndWhitelistGuard.validate("driver", "   "));
    }

    @Test
    @DisplayName("未知端名 → 抛异常（防拼错成静默无效）")
    void testUnknownEndRejected() {
        assertThrows(IllegalStateException.class,
                () -> EndWhitelistGuard.validate("manger", "ADMIN"));
        assertThrows(IllegalStateException.class,
                () -> EndWhitelistGuard.validate("", "ADMIN"));
    }

    @Test
    @DisplayName("未声明端身份 → 不受约束（领域服务不强制）")
    void testUndeclaredServiceSkipsGuard() {
        MockEnvironment env = new MockEnvironment();
        assertDoesNotThrow(() -> EndWhitelistGuard.validate(env));
    }

    @Test
    @DisplayName("环境变量路径：声明 driver 但缺名单 → 抛异常")
    void testEnvironmentPathRejectsMissingRoles() {
        MockEnvironment env = new MockEnvironment()
                .withProperty(EndWhitelistGuard.END_KIND_KEY, "driver");
        assertThrows(IllegalStateException.class, () -> EndWhitelistGuard.validate(env));
    }
}
