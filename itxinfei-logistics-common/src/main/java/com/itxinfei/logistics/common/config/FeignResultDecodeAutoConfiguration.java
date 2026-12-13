package com.itxinfei.logistics.common.config;

import com.itxinfei.logistics.common.feign.FeignResultConverterCustomizer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.cloud.openfeign.support.HttpMessageConverterCustomizer;
import org.springframework.context.annotation.Bean;

/**
 * 统一 Feign 结果解码自动装配。
 *
 * <p>注册 {@link FeignResultConverterCustomizer}（openfeign 官方全局扩展点），把每个 Feign 客户端的 JSON
 * 转换器替换为带 {@code Result} 壳拆包的版本：成功响应剥出 {@code data} 再反序列化；{@code code != 0}
 * 直接抛 {@link com.itxinfei.logistics.common.feign.FeignResultException}，避免失败响应被静默反序列化成
 * 全字段 null 对象（历史缺陷：管理端编辑运输任务失败仍对外返回 {@code code=0 success}）。</p>
 *
 * <p>未使用 openfeign 的服务（gateway/auth 等）因 {@link ConditionalOnClass} 不成立而整体跳过装配。</p>
 */
@AutoConfiguration
@ConditionalOnClass(HttpMessageConverterCustomizer.class)
public class FeignResultDecodeAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(FeignResultConverterCustomizer.class)
    public FeignResultConverterCustomizer feignResultConverterCustomizer() {
        return new FeignResultConverterCustomizer();
    }
}
