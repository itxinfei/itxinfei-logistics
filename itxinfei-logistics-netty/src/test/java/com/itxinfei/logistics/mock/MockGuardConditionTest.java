package com.itxinfei.logistics.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * mock 装配守门的 profile 一票否决行为。
 *
 * <p>回归背景（2027-01-02）：原实现只认 {@code prod} profile，但生产容器实际激活的是
 * {@code docker} profile（Dockerfile 的 CMD {@code --spring.profiles.active=docker}），
 * 生产从不激活 prod，导致第三把锁形同虚设。这里锁定该行为，避免后续再退化成只看 prod。</p>
 *
 * <p>本测试只覆盖 profile 否决这一条路径：Nacos 开关置 true（模拟配置已下发）、
 * 环境变量 XINFEI_MOCK_ENABLED 走 {@link System#getenv}，进程内无法设置，
 * 因此「三把锁全过」的正向用例不在此断言范围内。</p>
 */
class MockGuardConditionTest {

    @Test
    @DisplayName("docker profile 一票否决：即使 Nacos 开关为 true 也不装配 mock")
    void dockerProfileVetoesMock() {
        assertFalse(matches("docker"));
    }

    @Test
    @DisplayName("prod 与 production profile 同样一票否决")
    void prodProfilesVetoMock() {
        assertFalse(matches("prod"));
        assertFalse(matches("production"));
    }

    @Test
    @DisplayName("大小写不敏感：DOCKER / Prod 同样被否决")
    void profileMatchIsCaseInsensitive() {
        assertFalse(matches("DOCKER"));
        assertFalse(matches("Prod"));
    }

    @Test
    @DisplayName("生产 profile 与其他 profile 同时激活时，仍以生产 profile 否决")
    void productionProfileWinsOverOthers() {
        assertFalse(matches("default", "docker"));
    }

    @Test
    @DisplayName("未激活任何 profile 时不装配：环境变量锁未开")
    void noProfileWithoutEnvSwitchDoesNotAssemble() {
        assertFalse(matches());
    }

    /**
     * 按给定 profile 判定 mock 是否应装配。
     *
     * @param profiles 激活的 profile 列表，空数组表示不激活任何 profile
     */
    private static boolean matches(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        // 模拟 Nacos 下发该 key——生产侧已移除此 key，但守门逻辑必须在有 key 时也能否决
        environment.setProperty("xinfei.mock.generator.enabled", "true");
        ConditionContext context = mock(ConditionContext.class);
        when(context.getEnvironment()).thenReturn(environment);
        return new MockGuardCondition().matches(context, mock(AnnotatedTypeMetadata.class));
    }
}
