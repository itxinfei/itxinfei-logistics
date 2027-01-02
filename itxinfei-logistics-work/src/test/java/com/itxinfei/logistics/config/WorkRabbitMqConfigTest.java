package com.itxinfei.logistics.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * work 服务的 RabbitMQ 连接配置回归测试。
 *
 * <p>背景（2027-01-02）：work 有两个 {@code @RabbitListener}（车辆状态、司机状态），
 * 但 application.yml 与 Nacos 配置此前都没有 {@code spring.rabbitmq} 段，
 * 只能吃 Spring 默认值（localhost:5672 + guest/guest）——容器内该地址指向容器自身，
 * 两个监听器必然连不上。这里锁住配置项本身，防止后续被删掉或退回弱口令默认值。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@DisplayName("work 的 RabbitMQ 连接配置")
class WorkRabbitMqConfigTest {

    /**
     * 读取主文档（第一个 YAML 文档）的属性源。
     *
     * @return 主文档属性源
     * @throws IOException 读取 application.yml 失败
     */
    private static PropertySource<?> loadMainDocument() throws IOException {
        List<PropertySource<?>> documents = new YamlPropertySourceLoader()
                .load("work-application", new ClassPathResource("application.yml"));
        assertFalse(documents.isEmpty(), "application.yml 未加载到任何文档");
        return documents.get(0);
    }

    @Test
    @DisplayName("必须声明完整的 RabbitMQ 连接参数，且不落到 localhost")
    void 声明完整连接参数() throws IOException {
        PropertySource<?> main = loadMainDocument();
        assertEquals("${RABBITMQ_HOST:192.168.20.88}", main.getProperty("spring.rabbitmq.host"),
                "host 默认值必须是内网 RabbitMQ 地址，回落 localhost 会让容器连到自己");
        assertEquals("${RABBITMQ_PORT:5672}", main.getProperty("spring.rabbitmq.port"));
        assertEquals("${RABBITMQ_USERNAME:xf}", main.getProperty("spring.rabbitmq.username"));
        assertEquals("${RABBITMQ_VHOST:/}", main.getProperty("spring.rabbitmq.virtual-host"));
    }

    @Test
    @DisplayName("口令占位符不带内联默认值，缺变量即启动失败")
    void 口令占位符无内联默认值() throws IOException {
        PropertySource<?> main = loadMainDocument();
        String password = (String) main.getProperty("spring.rabbitmq.password");
        assertNotNull(password, "work 未配置 spring.rabbitmq.password");
        assertTrue(password.startsWith("${RABBITMQ_PASSWORD"),
                "口令占位符写法异常：" + password);
        assertFalse(password.contains(":"), "口令占位符不得带回退默认值：" + password);
    }
}
