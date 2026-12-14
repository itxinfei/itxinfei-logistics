package com.itxinfei.logistics.common.config;

import com.itxinfei.logistics.common.utils.DatePatterns;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.ext.javatime.ser.LocalDateSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalDateTimeSerializer;
import tools.jackson.databind.ext.javatime.ser.LocalTimeSerializer;
import tools.jackson.databind.module.SimpleModule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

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
                        new LocalTimeSerializer(DateTimeFormatter.ofPattern(DatePatterns.TIME)));
        return builder -> builder
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .addModule(module);
    }
}
