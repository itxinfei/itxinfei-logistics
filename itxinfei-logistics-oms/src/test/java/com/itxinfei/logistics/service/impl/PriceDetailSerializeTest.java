package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.common.json.BigDecimalSerializer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ORD-03 回归：OrderDTO.priceDetail（Map&lt;String,Object&gt; 含 BigDecimal）经 Jackson 3 序列化。
 * 必须同时注册全局 BigDecimalSerializer（生产口径），否则复现不出 createContextual 误用外层属性类型的问题。
 */
class PriceDetailSerializeTest {

    @Test
    void serializePriceDetail() throws Exception {
        OrderDTO dto = new OrderDTO();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("priceBasis", "RULE");
        detail.put("amount", new BigDecimal("44.00"));
        detail.put("totalWeight", new BigDecimal("5"));
        dto.setPriceDetail(detail);
        Map<String, Object> map = new HashMap<>();
        map.put("orderDto", dto);
        map.put("amount", "44.00");
        map.put("priceDetail", detail);

        SimpleModule module = new SimpleModule();
        module.addSerializer(BigDecimal.class, new BigDecimalSerializer());
        String json = JsonMapper.builder().addModule(module).build().writeValueAsString(map);

        assertTrue(json.contains("\"priceBasis\":\"RULE\""), json);
        assertTrue(json.contains("\"amount\":\"44.00\""), json);
        assertTrue(json.contains("\"totalWeight\":\"5.00\""), json);
    }
}
