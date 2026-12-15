package com.itxinfei.logistics.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Boot 4 起默认装配的是 Jackson 3（tools.jackson），容器里不再有 com.fasterxml 的 ObjectMapper Bean。
 * web-manager 中既有代码（如 LoadPlanPreviewService）仍按 Jackson 2 API 解析动态配置 JSON，
 * 缺 Bean 会直接导致启动失败，这里补一个兼容 Bean。
 *
 * <p>仅用于 readValue / convertValue 这类内部 JSON 解析，不参与 HTTP 报文序列化
 * （报文序列化仍由 Boot 4 默认的 Jackson 3 负责）。</p>
 */
@Configuration
public class JacksonCompatConfig {

    @Value("${spring.jackson.date-format:yyyy-MM-dd HH:mm:ss}")
    private String dateFormat;

    /**
     * Boot 4 Jackson 2 ObjectMapper（用于 convertValue/readValue 内部解析）。
     * 不能用 @ConditionalOnMissingBean —— Boot Jackson 2 自动配置会抢先注册一个裸的 ObjectMapper Bean
     * （没有 JavaTimeModule + LocalDateTimeDeserializer），导致这里跳过创建，
     * LoadPlanPreviewService 注入到的就是那个坏 Bean → LocalDateTime 解析失败 → page 返回空列表。
     */
    @Bean("jackson2ObjectMapper")
    public ObjectMapper jackson2ObjectMapper() {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(dateFormat);
        JavaTimeModule javaTimeModule = new JavaTimeModule();
        javaTimeModule.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(fmt));
        javaTimeModule.addDeserializer(LocalDateTime.class, new LocalDateTimeDeserializer(fmt));

        return new ObjectMapper()
                .registerModule(javaTimeModule)
                .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }
}
