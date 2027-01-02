package com.itxinfei.logistics.mock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@code spring.config.activate.on-profile} 的取反表达式在当前 Spring Boot 版本下真实生效。
 *
 * <p>背景：mock 数据生成器的开关从 Nacos 共享配置迁到各服务 application.yml 的条件段，
 * 条件表达式写成 {@code '!docker & !prod & !production'}。若该写法不被支持，
 * 生产容器（激活 docker profile）会照样装配 mock 生成器，属于安全回退失败，
 * 因此用真实配置加载路径验证，而不是只靠单测断言字符串。</p>
 */
class MockProfileActivationTest {

    private static final String MOCK_SWITCH = "xinfei.mock.generator.enabled";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withPropertyValues(
                    "spring.config.location=classpath:mock-activation-probe.yml",
                    "spring.cloud.nacos.config.enabled=false",
                    "spring.cloud.nacos.discovery.enabled=false");

    @Test
    @DisplayName("未激活任何 profile 时条件段生效，mock 开关为 true")
    void 未激活Profile时条件段生效() {
        runner.run(context -> assertThat(context.getEnvironment().getProperty(MOCK_SWITCH)).isEqualTo("true"));
    }

    @Test
    @DisplayName("激活 dev profile 时条件段生效，mock 开关为 true")
    void 激活DevProfile时条件段生效() {
        runner.withPropertyValues("spring.profiles.active=dev")
                .run(context -> assertThat(context.getEnvironment().getProperty(MOCK_SWITCH)).isEqualTo("true"));
    }

    @Test
    @DisplayName("激活 docker profile 时条件段不生效，mock 开关不存在")
    void 激活DockerProfile时条件段不生效() {
        runner.withPropertyValues("spring.profiles.active=docker")
                .run(context -> assertThat(context.getEnvironment().getProperty(MOCK_SWITCH)).isNull());
    }

    @Test
    @DisplayName("激活 prod profile 时条件段不生效，mock 开关不存在")
    void 激活ProdProfile时条件段不生效() {
        runner.withPropertyValues("spring.profiles.active=prod")
                .run(context -> assertThat(context.getEnvironment().getProperty(MOCK_SWITCH)).isNull());
    }

    @Test
    @DisplayName("激活 production profile 时条件段不生效，mock 开关不存在")
    void 激活ProductionProfile时条件段不生效() {
        runner.withPropertyValues("spring.profiles.active=production")
                .run(context -> assertThat(context.getEnvironment().getProperty(MOCK_SWITCH)).isNull());
    }
}
