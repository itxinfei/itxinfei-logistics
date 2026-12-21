package com.itxinfei.logistics.common.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.core.env.AbstractEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 弱默认凭据启动守卫（生产 fail-fast）。
 *
 * <p>用途：仓库内大量配置项写成 {@code ${MYSQL_PASSWORD:123456}}、{@code ${REDIS_PASSWORD:123456}}
 * 这类“带默认值的占位符”，dev 依赖这些默认值跑共享中间件栈，故不删除默认值，改为在启动期扫描：
 * prod profile 命中弱凭据直接拒绝启动，非 prod 仅告警，保持开发体验不变。</p>
 *
 * <p>为何遍历 {@link AbstractEnvironment#getPropertySources()} 而不是硬编码属性路径清单：
 * 同一份配置可能来自本地 yml、命令行参数、系统环境变量或 Nacos 注入的 PropertySource，
 * 只有逐个枚举可枚举属性源（{@link EnumerablePropertySource}）的属性名才能全部覆盖，
 * 避免漏掉 Nacos 侧下发而本地 yml 未出现的凭据项。属性值统一走
 * {@link Environment#getProperty(String)} 解析，以还原 {@code ${XXX:默认值}} 占位符的最终值。</p>
 *
 * <p>行为差异：满足任一条件即进入严格模式，命中即抛 {@link IllegalStateException}（只列属性名，
 * 不打印属性值）：① 激活任一 profile 忽略大小写等于 {@code prod}/{@code production}；
 * ② 配置项 {@code xf.security.weakCredentialCheck=strict}。不满足则逐条 warn 并提示“生产环境将拒绝启动”。</p>
 *
 * <p>为何不只认 profile：本项目部署实际激活的是 {@code docker} profile
 * （{@code Dockerfile CMD --spring.profiles.active=docker} 与 {@code deploy/apps/docker-compose.app.yml}），
 * 若仅认 {@code prod} 会导致守卫在现网完全不生效；因此额外提供显式开关，由生产部署注入
 * {@code xf.security.weakCredentialCheck=strict}（或改用 {@code prod} profile）。dev/test 不注入即保持告警。</p>
 *
 * <p>判定范围限白名单前缀段（datasource/redis/rabbitmq/nacos/minio/mail），属性名（含环境变量
 * 大写写法经 {@code _→.} 归一化后）以 password/secret/accesskey/secretkey/secret-key/access-key
 * 结尾；sa-token、jwt、license、业务 key 等一律跳过，避免误伤。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeakCredentialGuard implements ApplicationRunner {

    /** 只检查这些前缀段（小写包含匹配）——其他凭据体系不在本次防线的目标范围内。 */
    private static final String[] SCOPE_SEGMENTS = {"datasource", "redis", "rabbitmq", "nacos", "minio", "mail"};

    /** 只检查以这些后缀结尾的属性名（小写结尾匹配，含 minio 的连字符写法）。 */
    private static final String[] CREDENTIAL_SUFFIXES =
            {"password", "secret", "accesskey", "secretkey", "access-key", "secret-key"};

    /** 严格模式开关配置键：生产部署注入 strict 即可启用（不依赖 profile 命名）。 */
    private static final String STRICT_SWITCH_KEY = "xf.security.weakCredentialCheck";

    /** 直接视为生产的 profile 名。 */
    private static final Set<String> STRICT_PROFILES = Set.of("prod", "production");

    /** 弱值黑名单：忽略大小写、去空白、去首尾成对引号后比较；空串视为弱值。 */
    private static final List<String> WEAK_VALUES =
            List.of("", "123456", "root", "admin", "password", "1234567890", "xinfei123", "minioadmin");

    private final Environment environment;

    @Override
    public void run(ApplicationArguments args) {
        boolean strict = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> STRICT_PROFILES.contains(profile.toLowerCase(Locale.ROOT)))
                || "strict".equalsIgnoreCase(
                        String.valueOf(environment.getProperty(STRICT_SWITCH_KEY, "")).trim());

        if (!(environment instanceof AbstractEnvironment abstractEnvironment)) {
            log.warn("[安全] Environment 非 AbstractEnvironment（{}），跳过凭据弱值检查",
                    environment.getClass().getName());
            return;
        }

        // 用 Set 去重：同一逻辑属性可能同时出现在本地 yml 与 Nacos/系统环境变量两个 PropertySource 中，
        // 统一按归一化后的名字（_→.）去重，避免 SPRING_DATASOURCE_PASSWORD 与 spring.datasource.password 重复打印
        Set<String> weakNames = new LinkedHashSet<>();
        for (PropertySource<?> propertySource : abstractEnvironment.getPropertySources()) {
            if (!(propertySource instanceof EnumerablePropertySource<?> enumerable)) {
                continue;
            }
            for (String name : enumerable.getPropertyNames()) {
                if (!inScope(name)) {
                    continue;
                }
                // 走 Environment 解析，还原 ${XXX:默认值} 占位符的最终值
                String value = environment.getProperty(name);
                if (value == null) {
                    continue;
                }
                String normalized = stripQuotes(value.trim()).toLowerCase(Locale.ROOT);
                if (WEAK_VALUES.contains(normalized)) {
                    weakNames.add(relaxedName(name));
                }
            }
        }

        if (weakNames.isEmpty()) {
            log.info("[安全] 凭据弱值检查通过");
            return;
        }

        if (strict) {
            throw new IllegalStateException(
                    "[安全] 生产环境检测到弱默认凭据，禁止启动：" + String.join(", ", weakNames));
        }
        for (String name : weakNames) {
            log.warn("[安全] 检测到弱默认凭据：{}（生产环境将拒绝启动）", name);
        }
    }

    /**
     * 判定属性名是否落在本次检查范围内：白名单前缀段 + 凭据类后缀，两者都满足才检查。
     */
    private static boolean inScope(String name) {
        String relaxed = relaxedName(name);
        if (Arrays.stream(CREDENTIAL_SUFFIXES).noneMatch(relaxed::endsWith)) {
            return false;
        }
        return Arrays.stream(SCOPE_SEGMENTS).anyMatch(relaxed::contains);
    }

    /**
     * 归一化属性名：转小写并把下划线换成点，使 {@code SPRING_DATASOURCE_PASSWORD} 与
     * {@code spring.datasource.password} 视为同一逻辑属性。
     */
    private static String relaxedName(String name) {
        return name.toLowerCase(Locale.ROOT).replace('_', '.');
    }

    /**
     * 去掉环境变量/命令行注入时常见的首尾成对引号（{@code "123456"} → {@code 123456}），
     * 避免带引号的弱值绕过黑名单；不处理只单边出现的引号。
     */
    private static String stripQuotes(String value) {
        if (value.length() < 2) {
            return value;
        }
        char first = value.charAt(0);
        char last = value.charAt(value.length() - 1);
        boolean quoted = (first == '"' && last == '"') || (first == '\'' && last == '\'');
        return quoted ? value.substring(1, value.length() - 1) : value;
    }
}
