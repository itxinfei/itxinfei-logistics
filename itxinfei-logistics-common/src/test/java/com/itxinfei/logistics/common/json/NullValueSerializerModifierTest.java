package com.itxinfei.logistics.common.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * null 值序列化修饰器单测：String→""、List→[]、Map→{}、其余→""
 * （Jackson 3 迁移后用模块级 setSerializerModifier 实现）。
 */
@DisplayName("null值序列化修饰器")
class NullValueSerializerModifierTest {

    private static JsonMapper mapper() {
        SimpleModule module = new SimpleModule();
        module.setSerializerModifier(new NullValueSerializerModifier());
        return JsonMapper.builder().addModule(module).build();
    }

    static class Bean {
        public String text;
        public List<String> list;
        public Map<String, Object> map;
        public Integer number;
    }

    @Test
    @DisplayName("四类 null 属性分别输出 \"\" / [] / {} / \"\"")
    void nullsByDeclaredType() throws Exception {
        JsonNode node = mapper().valueToTree(new Bean());

        assertEquals("", node.get("text").asString());
        assertEquals(0, node.get("list").size());
        assertEquals(true, node.get("list").isArray());
        assertEquals(true, node.get("map").isObject());
        assertEquals(0, node.get("map").size());
        // 其余类型兜底为空串
        assertEquals("", node.get("number").asString());
    }

    @Test
    @DisplayName("Map 非空值含 BigDecimal 等非字符串值也能正常序列化")
    void mapWithNonStringValues() throws Exception {
        Bean bean = new Bean();
        bean.map = new java.util.LinkedHashMap<>();
        bean.map.put("priceBasis", "RULE");
        bean.map.put("amount", new java.math.BigDecimal("44.00"));

        JsonNode node = mapper().valueToTree(bean);
        assertEquals("RULE", node.get("map").get("priceBasis").asString());
        assertEquals("44.00", node.get("map").get("amount").asString());
    }

    @Test
    @DisplayName("getter 暴露的 Map 属性含 BigDecimal 也能正常序列化")
    void getterMapWithBigDecimal() throws Exception {
        GetterBean bean = new GetterBean();
        bean.setMap(new java.util.LinkedHashMap<>());
        bean.getMap().put("priceBasis", "RULE");
        bean.getMap().put("amount", new java.math.BigDecimal("44.00"));

        JsonNode node = mapper().valueToTree(bean);
        assertEquals("RULE", node.get("map").get("priceBasis").asString());
        assertEquals("44.00", node.get("map").get("amount").asString());
    }

    static class GetterBean {
        private Map<String, Object> map;

        public Map<String, Object> getMap() {
            return map;
        }

        public void setMap(Map<String, Object> map) {
            this.map = map;
        }
    }

    @Test
    @DisplayName("非空值不受影响")
    void nonNullValuesUnaffected() throws Exception {
        Bean bean = new Bean();
        bean.text = "hello";
        bean.list = List.of("a");
        bean.map = Map.of("k", "v");
        bean.number = 7;

        JsonNode node = mapper().valueToTree(bean);
        assertEquals("hello", node.get("text").asString());
        assertEquals("a", node.get("list").get(0).asString());
        assertEquals("v", node.get("map").get("k").asString());
        assertEquals(7, node.get("number").asInt());
    }
}
