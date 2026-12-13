package com.itxinfei.logistics.common.feign;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.support.HttpMessageConverterCustomizer;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;

import java.util.List;

/**
 * 全局 Feign JSON 转换器定制：把 openfeign 装配的 JSON 转换器原位替换为
 * {@link ResultUnwrapHttpMessageConverter}，从而让所有 Feign 客户端统一获得
 * 「Result 壳拆包 + code!=0 显式抛错」能力。
 *
 * <p>为什么用 {@link HttpMessageConverterCustomizer} 而不是自定义 Decoder：openfeign 的默认解码器
 * {@code SpringDecoder(FeignHttpMessageConverters)} 定义在<b>每个 Feign 客户端子上下文</b>的
 * {@code FeignClientsConfiguration} 中（见 spring-cloud-openfeign-core 5.0.4 字节码），主容器声明的
 * Decoder bean 会被子上下文的默认定义遮蔽；而 {@code FeignHttpMessageConverters} 会通过
 * {@code ObjectProvider<HttpMessageConverterCustomizer>} 回退收集父容器（主容器）中的定制器，
 * 这是官方提供的全局扩展点，对全部客户端生效且无需逐个 @FeignClient 声明 configuration。</p>
 */
@Slf4j
public final class FeignResultConverterCustomizer implements HttpMessageConverterCustomizer {

    @Override
    public void accept(List<HttpMessageConverter<?>> converters) {
        for (int i = 0; i < converters.size(); i++) {
            HttpMessageConverter<?> converter = converters.get(i);
            if (converter instanceof ResultUnwrapHttpMessageConverter) {
                // 幂等：同一进程内多个 Feign 客户端各自构建一次转换器列表，重复定制直接跳过
                return;
            }
            if (isJsonConverter(converter)) {
                converters.set(i, new ResultUnwrapHttpMessageConverter(converter));
                log.debug("Feign JSON 转换器已包装为 Result 拆包转换器：{}", converter.getClass().getSimpleName());
                return;
            }
        }
        log.warn("Feign 客户端转换器列表中未找到 JSON 转换器，Result 拆包定制未生效：{}",
                converters.stream().map(c -> c.getClass().getSimpleName()).toList());
    }

    /**
     * 只认支持 JSON 的转换器：字节/字符串/资源转换器的 supportedMediaTypes 是通配或文本，YAML/XML 是
     * yaml/xml 子类型，都不会命中；包装器内部按 delegate 实际能力（Smart/Generic/普通）分别委托，
     * 因此不依赖具体 Jackson 转换器类（Jackson 2/3、MappingJackson2/JacksonJson 均适用）。
     */
    private boolean isJsonConverter(HttpMessageConverter<?> converter) {
        for (MediaType mediaType : converter.getSupportedMediaTypes()) {
            String subtype = mediaType.getSubtype();
            if ("json".equalsIgnoreCase(subtype) || (subtype != null && subtype.endsWith("+json"))) {
                return true;
            }
        }
        return false;
    }
}
