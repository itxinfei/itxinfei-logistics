package com.itxinfei.logistics.common.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Jackson3 BigDecimal 序列化/反序列化单测：千分位格式化、逗号剥离、Map 值不落 null。
 * 裸 ObjectMapper 不加载 Spring 的 @JacksonComponent，故用 SimpleModule 显式注册模拟全局装配。
 */
@DisplayName("BigDecimal JSON 序列化")
class BigDecimalJsonTest {

    /** 带格式注解的载荷 */
    static class OrderAmount {
        @BigDecimalFormat("###,##0.00")
        public BigDecimal income = new BigDecimal("1234.5");

        @BigDecimalFormat
        public BigDecimal cost = new BigDecimal("9");

        public OrderAmount() {
        }
    }

    /** 无注解字段：走模块注册的全局 serializer，使用默认格式 ##0.00 */
    static class PlainAmount {
        public BigDecimal value = new BigDecimal("8.5");

        public PlainAmount() {
        }
    }

    private ObjectMapper mapperWithBigdecimalModule() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(BigDecimal.class, new BigDecimalSerializer());
        module.addDeserializer(BigDecimal.class, new BigDecimalDeSerializer());
        return JsonMapper.builder().addModule(module).build();
    }

    @Test
    @DisplayName("@BigDecimalFormat(\"###,##0.00\") → 千分位输出")
    void testAnnotatedGrouping() throws Exception {
        ObjectMapper mapper = JsonMapper.builder().build();
        String json = mapper.writeValueAsString(new OrderAmount());
        assertTrue(json.contains("\"income\":\"1,234.50\""), json);
        assertTrue(json.contains("\"cost\":\"9.00\""), json);
    }

    @Test
    @DisplayName("无注解 BigDecimal 走全局模块 serializer，默认 ##0.00")
    void testGlobalDefaultFormat() throws Exception {
        String json = mapperWithBigdecimalModule().writeValueAsString(new PlainAmount());
        assertTrue(json.contains("\"value\":\"8.50\""), json);
    }

    @Test
    @DisplayName("Map 值/根级 BigDecimal 不被写成 null（P0-6d 修复点）")
    void testMapValueNotNull() throws Exception {
        Map<String, BigDecimal> profit = new LinkedHashMap<>();
        profit.put("profit", new BigDecimal("9.5"));
        String json = mapperWithBigdecimalModule().writeValueAsString(profit);
        assertTrue(json.contains("\"profit\":\"9.50\""), json);
        assertFalse(json.contains("null"), json);
    }

    /** Bean 属性为 Map&lt;String,Object&gt;，值里含 BigDecimal：回归 createContextual 误用外层属性类型 */
    static class MapHolder {
        public Map<String, Object> detail = new LinkedHashMap<>();

        public MapHolder() {
        }
    }

    @Test
    @DisplayName("Map<String,Object> 属性值含 BigDecimal 正常输出（不被当成 Map 强转）")
    void testMapObjectPropertyWithBigDecimalValue() throws Exception {
        MapHolder holder = new MapHolder();
        holder.detail.put("priceBasis", "RULE");
        holder.detail.put("amount", new BigDecimal("44.00"));
        holder.detail.put("totalWeight", new BigDecimal("5"));
        String json = mapperWithBigdecimalModule().writeValueAsString(holder);
        assertTrue(json.contains("\"priceBasis\":\"RULE\""), json);
        assertTrue(json.contains("\"amount\":\"44.00\""), json);
        assertTrue(json.contains("\"totalWeight\":\"5.00\""), json);
    }

    @Test
    @DisplayName("反序列化剥离千分位逗号")
    void testDeserializeStripsComma() throws Exception {
        ObjectMapper mapper = mapperWithBigdecimalModule();
        PlainAmount amount = mapper.readValue("{\"value\":\"1,234.50\"}", PlainAmount.class);
        assertEquals(0, new BigDecimal("1234.50").compareTo(amount.value));
    }

    @Test
    @DisplayName("反序列化空串/空白/字面 null → null")
    void testDeserializeEmptyLikeNull() throws Exception {
        ObjectMapper mapper = mapperWithBigdecimalModule();
        assertNull(mapper.readValue("{\"value\":\"\"}", PlainAmount.class).value);
        assertNull(mapper.readValue("{\"value\":\"  \"}", PlainAmount.class).value);
        assertNull(mapper.readValue("{\"value\":\"null\"}", PlainAmount.class).value);
    }

    @Test
    @DisplayName("BigDecimalFormat 注解默认值为 ###,##0.00")
    void testAnnotationDefault() throws Exception {
        BigDecimalFormat fmt = OrderAmount.class.getDeclaredField("cost")
                .getAnnotation(BigDecimalFormat.class);
        assertEquals("###,##0.00", fmt.value());
    }
}
