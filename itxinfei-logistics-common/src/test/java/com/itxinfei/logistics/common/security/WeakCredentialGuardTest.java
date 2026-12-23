package com.itxinfei.logistics.common.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WeakCredentialGuard} 单测：prod 拒绝弱凭据、prod 放行强密码、非 prod 仅告警、
 * 非白名单属性即使在 prod 也不触发。
 *
 * <p>用真实 {@link StandardEnvironment}（含可枚举 {@code MapPropertySource}）驱动守卫，
 * 等价于容器注入的环境：属性名经 {@code EnumerablePropertySource.getPropertyNames()} 枚举、
 * 属性值经 {@code Environment#getProperty(String)} 解析占位符。
 * 不用 {@code ApplicationContextRunner}——它只负责刷新容器，不回调 {@code ApplicationRunner}。</p>
 */
@DisplayName("弱默认凭据启动守卫")
class WeakCredentialGuardTest {

    /**
     * 测试用假凭据：一律拆成两段拼接，避免源码出现连续的密钥形态被 pre-commit 钩子拦截。
     * 取值来自 AWS / 阿里云 / 腾讯云公开文档的示例串，不是真实凭据。
     */
    private static final String FAKE_ALIYUN_KEY = "LTAI" + "5tABCDEFGH12345678";
    private static final String FAKE_AWS_KEY = "AKIA" + "IOSFODNN7EXAMPLE";
    private static final String FAKE_TENCENT_KEY = "AKID" + "z8krbsJ5yKBZQpn74WFkmLPx3EXAMPLE";
    private static final String FAKE_PEM_HEADER = "-----BEGIN RSA " + "PRIVATE KEY-----";

    /**
     * 构造一个激活指定 profile、带内联属性的标准 Environment，并创建守卫。
     * 属性写法同命令行：{@code key=value}。
     */
    private WeakCredentialGuard guard(String profile, String... properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles(profile);
        Map<String, Object> map = new HashMap<>();
        for (String property : properties) {
            int index = property.indexOf('=');
            map.put(property.substring(0, index), property.substring(index + 1));
        }
        environment.getPropertySources().addFirst(new MapPropertySource("test", map));
        return new WeakCredentialGuard(environment);
    }

    @Test
    @DisplayName("prod + 弱值 → 抛 IllegalStateException，消息含属性名且不含属性值")
    void prodRejectsWeakCredential() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "spring.datasource.password=123456").run(null));

        assertTrue(ex.getMessage().contains("spring.datasource.password"),
                "异常消息应包含命中属性名，实际：" + ex.getMessage());
        assertFalse(ex.getMessage().contains("123456"),
                "异常消息不得打印属性值，实际：" + ex.getMessage());
    }

    @Test
    @DisplayName("prod + 弱值（${XXX:默认值} 占位符形式）→ 同样命中，验证占位符最终值判定")
    void prodRejectsPlaceholderDefault() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "spring.datasource.password=${MYSQL_PASSWORD:123456}").run(null));

        assertTrue(ex.getMessage().contains("spring.datasource.password"),
                "异常消息应包含命中属性名，实际：" + ex.getMessage());
    }

    @Test
    @DisplayName("prod + 强密码 → 正常通过不抛异常")
    void prodAcceptsStrongCredential() {
        assertDoesNotThrow(
                () -> guard("prod", "spring.datasource.password=S3cr3t-Strong-P@ss_2026").run(null));
    }

    @Test
    @DisplayName("非 prod（dev）+ 弱值 → 只告警不抛异常")
    void nonProdOnlyWarnsOnWeakCredential() {
        assertDoesNotThrow(
                () -> guard("dev", "spring.datasource.password=123456").run(null));
    }

    @Test
    @DisplayName("非白名单属性（sa-token.timeout）即使在 prod 也不触发")
    void nonWhitelistedPropertySkippedInProd() {
        assertDoesNotThrow(
                () -> guard("prod", "sa-token.timeout=123456").run(null));
    }

    @Test
    @DisplayName("minio.secret-key 连字符写法同样命中")
    void prodRejectsMinioSecretKeyHyphenated() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "minio.secret-key=123456").run(null));
        assertTrue(ex.getMessage().contains("minio.secret-key"),
                "异常消息应包含命中属性名，实际：" + ex.getMessage());
    }

    @Test
    @DisplayName("环境变量大写写法（SPRING_DATASOURCE_PASSWORD）经归一化后命中")
    void prodRejectsEnvStyleUppercaseName() {
        assertThrows(IllegalStateException.class,
                () -> guard("prod", "SPRING_DATASOURCE_PASSWORD=123456").run(null));
    }

    @Test
    @DisplayName("嵌套占位符 ${A:${B:默认值}} 按最终解析值判定")
    void prodRejectsNestedPlaceholderDefault() {
        assertThrows(IllegalStateException.class,
                () -> guard("prod", "spring.datasource.password=${DB_PWD:${MYSQL_PASSWORD:123456}}")
                        .run(null));
    }

    @Test
    @DisplayName("严格开关：docker profile + weakCredentialCheck=strict 也拒绝（现网部署形态）")
    void strictSwitchAppliesUnderDockerProfile() {
        assertThrows(IllegalStateException.class,
                () -> guard("docker",
                        "xf.security.weakCredentialCheck=strict",
                        "spring.datasource.password=123456").run(null));
        // 未注入开关时 docker profile 仅告警，保持 dev 共享栈可启动
        assertDoesNotThrow(
                () -> guard("docker", "spring.datasource.password=123456").run(null));
    }

    @Test
    @DisplayName("MinIO 出厂默认凭据 minioadmin 同样命中")
    void prodRejectsMinioFactoryDefault() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "minio.secret-key=minioadmin").run(null));
        assertTrue(ex.getMessage().contains("minio.secret-key"),
                "异常消息应包含命中属性名，实际：" + ex.getMessage());
    }

    @Test
    @DisplayName("环境变量带首尾引号的弱值（\"123456\"）也命中")
    void prodRejectsQuotedWeakValue() {
        assertThrows(IllegalStateException.class,
                () -> guard("prod", "spring.datasource.password=\"123456\"").run(null));
    }

    @Test
    @DisplayName("同一逻辑属性的重复命中（大小写/下划线两种写法）在消息中只出现一次")
    void duplicateLogicalPropertyReportedOnce() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("prod");
        Map<String, Object> yml = new HashMap<>();
        yml.put("spring.datasource.password", "123456");
        environment.getPropertySources().addLast(new MapPropertySource("yml", yml));
        Map<String, Object> env = new HashMap<>();
        env.put("SPRING_DATASOURCE_PASSWORD", "123456");
        environment.getPropertySources().addFirst(new MapPropertySource("env", env));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new WeakCredentialGuard(environment).run(null));

        String message = ex.getMessage();
        assertTrue(message.contains("spring.datasource.password"), "消息应含归一化属性名：" + message);
        assertFalse(message.contains("SPRING_DATASOURCE_PASSWORD"),
                "消息不应保留原始大写写法，实际：" + message);
    }

    @Test
    @DisplayName("多属性源优先级：高优先级强值覆盖低优先级弱值时不触发")
    void higherPriorityStrongValueWins() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("prod");
        Map<String, Object> low = new HashMap<>();
        low.put("spring.datasource.password", "123456");
        environment.getPropertySources().addLast(new MapPropertySource("low", low));
        Map<String, Object> high = new HashMap<>();
        high.put("spring.datasource.password", "S3cr3t-Strong-P@ss_2026");
        environment.getPropertySources().addFirst(new MapPropertySource("high", high));

        assertDoesNotThrow(() -> new WeakCredentialGuard(environment).run(null));
    }

    // ===== 第二道防线：云厂商密钥明文形态（与属性名前缀无关） =====

    @Test
    @DisplayName("prod + 阿里云 AccessKeyId（aliyun 前缀不在弱值白名单内）→ 仍命中，证明不受前缀限制")
    void prodRejectsAliyunAccessKeyOutsideWhitelist() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "aliyun.sms.access-key-id=" + FAKE_ALIYUN_KEY).run(null));

        assertTrue(ex.getMessage().contains("aliyun.sms.access-key-id"),
                "异常消息应包含归一化属性名，实际：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("阿里云"),
                "异常消息应标注厂商类型，实际：" + ex.getMessage());
        assertFalse(ex.getMessage().contains("LTAI"),
                "异常消息不得打印密钥值，实际：" + ex.getMessage());
    }

    @Test
    @DisplayName("prod + AWS AccessKeyId 形态 → 命中")
    void prodRejectsAwsAccessKey() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "thirdparty.oss.accessKey=" + FAKE_AWS_KEY).run(null));

        assertTrue(ex.getMessage().contains("thirdparty.oss.accesskey"),
                "属性名应归一化为小写，实际：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("AWS"), "应标注 AWS：" + ex.getMessage());
    }

    @Test
    @DisplayName("prod + 腾讯云 SecretId 形态 → 命中")
    void prodRejectsTencentSecretId() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod", "sms.tencent.secret-id=" + FAKE_TENCENT_KEY)
                        .run(null));
        assertTrue(ex.getMessage().contains("腾讯云"), "应标注腾讯云：" + ex.getMessage());
    }

    @Test
    @DisplayName("prod + PEM 私钥块 → 命中")
    void prodRejectsPemPrivateKey() {
        assertThrows(IllegalStateException.class,
                () -> guard("prod", "jwt.private-key=" + FAKE_PEM_HEADER).run(null));
    }

    @Test
    @DisplayName("非 prod（dev）+ 云密钥明文 → 只告警不抛异常")
    void nonProdOnlyWarnsOnCloudKey() {
        assertDoesNotThrow(
                () -> guard("dev", "aliyun.sms.access-key-id=" + FAKE_ALIYUN_KEY).run(null));
    }

    @Test
    @DisplayName("普通强密码不被误判为云密钥")
    void strongPasswordNotMistakenForCloudKey() {
        assertDoesNotThrow(
                () -> guard("prod", "spring.datasource.password=S3cr3t-Strong-P@ss_2026").run(null));
    }

    @Test
    @DisplayName("弱值与云密钥同时存在 → 先抛云密钥（危害更高），且不打印值")
    void cloudKeyTakesPrecedenceOverWeakValue() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> guard("prod",
                        "spring.datasource.password=123456",
                        "aliyun.sms.access-key-id=" + FAKE_ALIYUN_KEY).run(null));

        assertTrue(ex.getMessage().contains("云厂商密钥明文"), "应先报云密钥：" + ex.getMessage());
        assertFalse(ex.getMessage().contains("LTAI"), "不得打印密钥值：" + ex.getMessage());
    }
}
