package com.itxinfei.logistics.common.feign;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Result 拆包转换器单测：验证「成功壳拆 data」「失败壳抛异常」「普通对象原样透传」三条分支。
 *
 * <p>这是 Feign 统一结果治理的核心守卫——若有人改坏拆包逻辑（如把失败壳静默反序列化成全 null 对象），
 * 本测试应立即变红。</p>
 */
class ResultUnwrapHttpMessageConverterTest {

    private final ResultUnwrapHttpMessageConverter converter =
            new ResultUnwrapHttpMessageConverter(new JacksonJsonHttpMessageConverter());

    @Test
    void codeZeroWithData_shouldUnwrapDataOnly() throws IOException {
        Object result = converter.read(Map.class, null,
                json("{\"code\":0,\"msg\":\"success\",\"data\":{\"id\":\"1\",\"name\":\"测试\"}}"));

        assertThat(result).isInstanceOf(Map.class);
        Map<?, ?> map = (Map<?, ?>) result;
        assertThat(map.get("id")).isEqualTo("1");
        assertThat(map.get("name")).isEqualTo("测试");
        assertThat(map.containsKey("code")).isFalse();
        assertThat(map.containsKey("msg")).isFalse();
    }

    @Test
    void codeNonZero_shouldThrowFeignResultException() {
        assertThatThrownBy(() -> converter.read(Map.class, null,
                json("{\"code\":400,\"msg\":\"参数非法\"}")))
                .isInstanceOf(FeignResultException.class)
                .satisfies(e -> {
                    FeignResultException fe = (FeignResultException) e;
                    assertThat(fe.getCode()).isEqualTo(400);
                    assertThat(fe.getMessage()).isEqualTo("参数非法");
                });
    }

    @Test
    void plainObject_shouldDelegateAsIs() throws IOException {
        Object result = converter.read(Map.class, null, json("{\"id\":\"9\"}"));

        assertThat(((Map<?, ?>) result).get("id")).isEqualTo("9");
    }

    @Test
    void codeZeroWithNullData_shouldNotThrow() throws IOException {
        Object result = converter.read(Map.class, null,
                json("{\"code\":0,\"msg\":\"success\",\"data\":null}"));

        assertThat(result).isNotNull();
    }

    private static HttpInputMessage json(String body) {
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
            }

            @Override
            public HttpHeaders getHeaders() {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                return headers;
            }
        };
    }
}
