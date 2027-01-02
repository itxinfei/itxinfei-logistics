package com.itxinfei.logistics.common.feign;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.GenericHttpMessageConverter;
import org.springframework.core.ResolvableType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.SmartHttpMessageConverter;
import org.springframework.util.StreamUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;

/**
 * Feign 响应解码的 JSON 转换器包装：把下游 {@code Result} 壳拆包成 Feign 接口声明的裸类型，失败时抛
 * {@link FeignResultException}。
 *
 * <p>背景：项目各业务服务（work/oms/base/...）正常返回裸 DTO，但抛异常时由 GlobalExceptionHandler 统一返回
 * {@code {code,msg,data}}。若 Feign 接口声明的是裸 DTO，原 Jackson 转换器会把 {@code code/msg/data}
 * 当未知字段忽略，得到「全字段 null 对象」，调用方无法感知失败（历史实测：管理端编辑运输任务失败仍对外
 * 返回 {@code code=0 success}）。</p>
 *
 * <p>实现要点：本包装器只负责<b>结构判断与拆包</b>（是否 Result 壳、截取 data），真正的字段反序列化仍委托给
 * openfeign 装配的原始 JSON 转换器（其中含各服务 JsonMapperBuilderCustomizer 定制，如枚举双格式、时间格式），
 * 因此读侧契约与出站一致，且不依赖任何服务暴露 ObjectMapper bean。</p>
 *
 * <p>介入条件（保守，避免误伤）：仅当请求 Content-Type 含 json、响应体顶层为对象、且同时含 {@code code}
 * 与 {@code msg} 字段时才按 Result 壳处理；其余情况（文件流、Excel、普通业务对象、网关错误页）原样委托，
 * 行为不变。{@code write} 全程委托，Feign 请求体的编码行为不受影响。</p>
 */
public final class ResultUnwrapHttpMessageConverter implements GenericHttpMessageConverter<Object> {

    private static final String CONTENT_TYPE_HEADER = "Content-Type";

    /**
     * 仅用于结构判断（是否 Result 壳、截取 data），不参与业务字段反序列化。
     */
    private static final JsonMapper STRUCT_MAPPER = JsonMapper.builder().build();

    private final HttpMessageConverter<?> delegate;

    public ResultUnwrapHttpMessageConverter(HttpMessageConverter<?> delegate) {
        this.delegate = delegate;
    }

    @Override
    public List<MediaType> getSupportedMediaTypes() {
        return delegate.getSupportedMediaTypes();
    }

    @Override
    public boolean canRead(Class<?> clazz, MediaType mediaType) {
        if (delegate instanceof SmartHttpMessageConverter<?> smart) {
            return smart.canRead(ResolvableType.forClass(clazz), mediaType);
        }
        return delegate.canRead(clazz, mediaType);
    }

    @Override
    public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
        if (delegate instanceof SmartHttpMessageConverter<?> smart) {
            return smart.canRead(ResolvableType.forType(type), mediaType);
        }
        if (delegate instanceof GenericHttpMessageConverter<?> generic) {
            return generic.canRead(type, contextClass, mediaType);
        }
        return type instanceof Class<?> clazz && delegate.canRead(clazz, mediaType);
    }

    @Override
    public Object read(Class<? extends Object> clazz, HttpInputMessage inputMessage) throws IOException {
        return read((Type) clazz, null, inputMessage);
    }

    @Override
    public Object read(Type type, Class<?> contextClass, HttpInputMessage inputMessage) throws IOException {
        byte[] bytes = StreamUtils.copyToByteArray(inputMessage.getBody());
        if (!isJson(inputMessage)) {
            return delegateRead(type, contextClass, bytes, inputMessage.getHeaders());
        }
        JsonNode root;
        try {
            root = STRUCT_MAPPER.readTree(bytes);
        } catch (Exception e) {
            // 不是合法 JSON（如空体/被截断），保持原有行为交给下游转换器处理
            return delegateRead(type, contextClass, bytes, inputMessage.getHeaders());
        }
        if (root == null || !root.isObject() || !root.has("code") || !root.has("msg")) {
            return delegateRead(type, contextClass, bytes, inputMessage.getHeaders());
        }
        // code 非数字（如 "500" 被写成字符串、或返回体结构异常）时 Jackson 的 asInt(0) 会静默当成功，
        // 使失败响应被当成 data 拆包返回；这里显式判类型，非法即按远程异常抛出。
        JsonNode codeNode = root.path("code");
        // auth v1 体系成功码是字符串 "00000"（auth ApiResult.SUCCESS），精确匹配放行拆包；
        // 其它字符串 code（A0230/B0000 等）仍按异常抛出，不静默把失败体当成功
        if (codeNode.isTextual() && "00000".equals(codeNode.asText())) {
            JsonNode okData = root.get("data");
            if (okData == null || okData.isNull() || isDeclaredResultType(type)) {
                return delegateRead(type, contextClass, bytes, inputMessage.getHeaders());
            }
            return delegateRead(type, contextClass, STRUCT_MAPPER.writeValueAsBytes(okData), inputMessage.getHeaders());
        }
        if (!codeNode.isNumber()) {
            throw new FeignResultException(500,
                    root.path("msg").asString("远程服务响应格式异常"));
        }
        int code = codeNode.asInt();
        if (code != 0) {
            String msg = root.path("msg").asString("远程服务调用失败");
            throw new FeignResultException(code, msg);
        }
        JsonNode data = root.get("data");
        if (data == null || data.isNull() || isDeclaredResultType(type)) {
            return delegateRead(type, contextClass, bytes, inputMessage.getHeaders());
        }
        return delegateRead(type, contextClass, STRUCT_MAPPER.writeValueAsBytes(data), inputMessage.getHeaders());
    }

    @Override
    public boolean canWrite(Class<?> clazz, MediaType mediaType) {
        return delegate.canWrite(clazz, mediaType);
    }

    @Override
    public boolean canWrite(Type type, Class<?> contextClass, MediaType mediaType) {
        if (delegate instanceof SmartHttpMessageConverter<?> smart) {
            return smart.canWrite(ResolvableType.forType(type), contextClass, mediaType);
        }
        if (delegate instanceof GenericHttpMessageConverter<?> generic) {
            return generic.canWrite(type, contextClass, mediaType);
        }
        return type instanceof Class<?> clazz && delegate.canWrite(clazz, mediaType);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void write(Object value, MediaType contentType, HttpOutputMessage outputMessage) throws IOException {
        ((HttpMessageConverter) delegate).write(value, contentType, outputMessage);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void write(Object value, Type type, MediaType contentType, HttpOutputMessage outputMessage) throws IOException {
        if (delegate instanceof SmartHttpMessageConverter<?> smart) {
            ((SmartHttpMessageConverter) smart).write(value, ResolvableType.forType(type), contentType, outputMessage,
                    java.util.Map.of());
        } else if (delegate instanceof GenericHttpMessageConverter<?> generic) {
            ((GenericHttpMessageConverter) generic).write(value, type, contentType, outputMessage);
        } else {
            ((HttpMessageConverter) delegate).write(value, contentType, outputMessage);
        }
    }

    /**
     * 委托原始转换器读取指定字节，保持 Content-Type 头不变。
     */
    private Object delegateRead(Type type, Class<?> contextClass, byte[] bytes, HttpHeaders headers) throws IOException {
        HttpInputMessage message = new SimpleHttpInputMessage(bytes, headers);
        if (delegate instanceof SmartHttpMessageConverter<?> smart) {
            return smart.read(ResolvableType.forType(type), message, java.util.Map.of());
        }
        if (delegate instanceof GenericHttpMessageConverter<?> generic) {
            return generic.read(type, contextClass, message);
        }
        if (type instanceof Class<?> clazz) {
            @SuppressWarnings("unchecked")
            HttpMessageConverter<Object> target = (HttpMessageConverter<Object>) delegate;
            return target.read(clazz, message);
        }
        // 泛型类型无 Generic 转换器可用时，用结构 mapper 兜底（与上游 Jackson 配置无关的纯字段映射）
        return STRUCT_MAPPER.readValue(bytes, STRUCT_MAPPER.constructType(type));
    }

    private boolean isJson(HttpInputMessage inputMessage) {
        for (String value : headerValues(inputMessage.getHeaders())) {
            if (value != null && value.toLowerCase(java.util.Locale.ROOT).contains("json")) {
                return true;
            }
        }
        return false;
    }

    private List<String> headerValues(HttpHeaders headers) {
        return headers.getOrDefault(CONTENT_TYPE_HEADER, List.of());
    }

    /**
     * Feign 响应声明的类型本身就是 Result 时不剥 data（极少见，保留原语义）。
     */
    private boolean isDeclaredResultType(Type type) {
        if (type instanceof Class) {
            return com.itxinfei.logistics.common.utils.Result.class.isAssignableFrom((Class<?>) type);
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            return com.itxinfei.logistics.common.utils.Result.class.isAssignableFrom(raw);
        }
        return false;
    }

    /**
     * 最小 HttpInputMessage 实现：让被委托的转换器能读字节体与 Content-Type。
     */
    private static final class SimpleHttpInputMessage implements HttpInputMessage {

        private final byte[] body;

        private final HttpHeaders headers;

        private SimpleHttpInputMessage(byte[] body, HttpHeaders headers) {
            this.body = body;
            this.headers = headers;
        }

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(body == null ? new byte[0] : body);
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }
    }
}
