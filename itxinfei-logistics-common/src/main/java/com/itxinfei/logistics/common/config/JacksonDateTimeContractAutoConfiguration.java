package com.itxinfei.logistics.common.config;

import com.itxinfei.logistics.common.utils.DatePatterns;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.ext.javatime.deser.LocalDateDeserializer;
import tools.jackson.databind.ext.javatime.deser.LocalTimeDeserializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalTimeSerializer;
import tools.jackson.databind.module.SimpleModule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * java.time 序列化契约统一（Boot 4 / Jackson 3 全局兜底）。
 *
 * <p>背景：时间序列化器此前只挂在部分模块——web-manager 的注册在被单体排除的启动类里，
 * dispatch/web-customer 等走 extendMessageConverters 自定义转换器（单体模式短路跳过），
 * auth/oms 等完全没有配置。同一条 HTTP 契约因此出现三种形态：
 * auth 输出数组 [年,月,日,时,分,秒]（Jackson 3 将 WRITE_DATES_AS_TIMESTAMPS 移入
 * DateTimeFeature 且默认开启，Boot 4.0.10 的 JacksonProperties 未暴露该开关的配置属性）、
 * oms 输出 ISO "yyyy-MM-dd'T'HH:mm:ss"、work/base 输出 "yyyy-MM-dd HH:mm:ss"。</p>
 *
 * <p>此处在容器默认 JsonMapper 上统一注册 "yyyy-MM-dd HH:mm:ss" 系列序列化器并关闭时间戳模式，
 * 单体与微服务两版口径一致；已替换自定义转换器的服务（extendMessageConverters 路径）不受影响。
 * 反序列化不在此注册：dispatch/web-* 的 FLEXIBLE 解析器（兼容空格与 ISO）已在各自 customizer 中生效。</p>
 */
@AutoConfiguration
@ConditionalOnClass(JsonMapperBuilderCustomizer.class)
public class JacksonDateTimeContractAutoConfiguration {

    @Bean
    public JsonMapperBuilderCustomizer javaTimeContractCustomizer() {
        SimpleModule module = new SimpleModule()
                .addSerializer(LocalDateTime.class,
                        new LocalDateTimeSerializer(DateTimeFormatter.ofPattern(DatePatterns.DATE_TIME)))
                .addSerializer(LocalDate.class,
                        new LocalDateSerializer(DateTimeFormatter.ofPattern(DatePatterns.DATE)))
                .addSerializer(LocalTime.class,
                        new LocalTimeSerializer(DateTimeFormatter.ofPattern(DatePatterns.TIME)))
                // 反序列化：兼容"空格"与 ISO 'T' 两种格式（2026-12-15 E2E 暴露的跨服务解码故障）
                .addDeserializer(LocalDateTime.class, FLEXIBLE_DATE_TIME)
                .addDeserializer(LocalDate.class,
                        new LocalDateDeserializer(DateTimeFormatter.ofPattern(DatePatterns.DATE)))
                .addDeserializer(LocalTime.class,
                        new LocalTimeDeserializer(DateTimeFormatter.ofPattern(DatePatterns.TIME)));
        return builder -> builder
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .addModule(module);
    }

    /**
     * LocalDateTime 反序列化同时接受两种线上格式（缺一即跨服务 Feign 解码失败）：
     * ① {@code "yyyy-MM-dd HH:mm:ss"}——本项目全局序列化契约（本类上面那几个 Serializer 的输出）；
     * ② ISO {@code "yyyy-MM-dd'T'HH:mm:ss[.纳秒]"}——Jackson 默认 / 第三方回调常见格式。
     *
     * <p>踩坑实录：此前只注册序列化器、反序列化交给 Jackson 默认（只认 ISO），
     * 于是 work 调用 oms 的 {@code OrderFeign} 时，oms 输出 {@code "2026-10-14 09:50:00"}，
     * work 侧直接抛 {@code HttpMessageNotReadableException}，波及配载发运（departure）
     * 与司机提货整条链路。凡是"某服务调另一个服务、对方 DTO 里有 LocalDateTime"的调用都会中招，
     * 因此把兼容解析放到 common 自动配置里统一生效，而不是逐服务各写一份。</p>
     */
    private static final ValueDeserializer<LocalDateTime> FLEXIBLE_DATE_TIME =
            new ValueDeserializer<LocalDateTime>() {
                @Override
                public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) {
                    String value = p.getValueAsString();
                    if (value == null || value.isBlank()) {
                        return null;
                    }
                    String text = value.trim();
                    try {
                        return LocalDateTime.parse(text, DateTimeFormatter.ofPattern(DatePatterns.DATE_TIME));
                    } catch (DateTimeParseException ignored) {
                        // 非"空格"格式，按 ISO-8601 兜底（含 T 与纳秒）
                        return LocalDateTime.parse(text);
                    }
                }
            };
}
