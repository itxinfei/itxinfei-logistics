package com.itxinfei.logistics.common.converter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * EnumDeserializer 端到端单测：JSON 对象中的 code 字段经枚举静态 get(String) 反射还原；
 * 缺 code / 空值返回 null。走真实 Jackson3 解析链路（module 注册到具体枚举类型）。
 */
@DisplayName("枚举反序列化器")
class EnumDeserializerTest {

    enum Status {
        ENABLED("1"), DISABLED("0");

        private final String code;

        Status(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }

        public static Status get(String code) {
            for (Status s : values()) {
                if (s.code.equals(code)) {
                    return s;
                }
            }
            return null;
        }
    }

    static class Dto {
        public Status status;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private ObjectMapper mapper() {
        SimpleModule module = new SimpleModule();
        module.addDeserializer(Status.class, (ValueDeserializer) EnumDeserializer.INSTANCE);
        return JsonMapper.builder().addModule(module).build();
    }

    @Test
    @DisplayName("{\"code\":\"1\"} → ENABLED，{\"code\":\"0\"} → DISABLED")
    void testCodeResolved() throws Exception {
        ObjectMapper mapper = mapper();
        assertEquals(Status.ENABLED, mapper.readValue("{\"status\":{\"code\":\"1\"}}", Dto.class).status);
        assertEquals(Status.DISABLED, mapper.readValue("{\"status\":{\"code\":\"0\"}}", Dto.class).status);
    }

    @Test
    @DisplayName("未知 code → get 返回 null；无 code 字段 → null")
    void testUnknownAndMissingCode() throws Exception {
        ObjectMapper mapper = mapper();
        assertNull(mapper.readValue("{\"status\":{\"code\":\"9\"}}", Dto.class).status);
        assertNull(mapper.readValue("{\"status\":{}}", Dto.class).status);
        assertNull(mapper.readValue("{\"status\":{\"code\":\"\"}}", Dto.class).status);
    }
}
