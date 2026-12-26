package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PickupDispatchDTO 组装单测（R-web-courier-002）：订单查无/下游降级时必须降级为空信息，
 * 不能因为 orderMap 未命中而抛 NPE 让整页 500；正常路径的字段仍要完整。
 */
class PickupDispatchDTOTest {

    private static TaskPickupDispatchDTO item(long id, long orderId) {
        TaskPickupDispatchDTO dto = new TaskPickupDispatchDTO();
        dto.setId(id);
        dto.setOrderId(orderId);
        dto.setTaskType(PickupDispatchTaskType.PICKUP.getCode());
        dto.setStatus(1);
        return dto;
    }

    private static OrderDTO order(long id) {
        OrderDTO dto = new OrderDTO();
        dto.setReceiverName("收件人");
        dto.setSenderName("发件人");
        dto.setReceiverProvinceId("110000");
        dto.setReceiverCityId("110100");
        dto.setReceiverCountyId("110101");
        dto.setReceiverAddress("长安街1号");
        dto.setSenderProvinceId("310000");
        dto.setSenderCityId("310100");
        dto.setSenderCountyId("310101");
        dto.setSenderAddress("外滩2号");
        return dto;
    }

    @Test
    void shouldDegradeWhenOrderMissing() {
        Map<Long, TransportOrderDTO> tranOrderMap = new HashMap<>();
        Map<String, OrderDTO> orderMap = new HashMap<>();
        Map<Long, AreaDTO> areaMap = new HashMap<>();

        PickupDispatchDTO result = assertDoesNotThrow(
                () -> new PickupDispatchDTO(item(100L, 9L), tranOrderMap, orderMap, areaMap));

        assertEquals("100", result.getId());
        assertEquals("9", result.getOrderNumber());
        assertEquals("", result.getReceiver(), "订单缺失时收件人应为空串而非 NPE");
        assertEquals("", result.getSender());
        assertEquals("", result.getAddress());
        assertTrue(result.getReceiverAddress().isEmpty());
        assertTrue(result.getSenderAddress().isEmpty());
        assertEquals(0L, result.getFinishTime(), "无预计时间时剩余时间取 0");
    }

    @Test
    void shouldPopulateFieldsWhenOrderPresent() {
        Map<Long, TransportOrderDTO> tranOrderMap = new HashMap<>();
        Map<String, OrderDTO> orderMap = new HashMap<>();
        orderMap.put("9", order(9L));
        Map<Long, AreaDTO> areaMap = new HashMap<>();
        AreaDTO province = new AreaDTO();
        province.setName("北京市");
        areaMap.put(110000L, province);

        PickupDispatchDTO result =
                new PickupDispatchDTO(item(100L, 9L), tranOrderMap, orderMap, areaMap);

        assertEquals("收件人", result.getReceiver());
        assertEquals("发件人", result.getSender());
        assertTrue(result.getReceiverAddress().startsWith("北京市"), "省名应拼进地址");
        assertTrue(result.getReceiverAddress().endsWith("长安街1号"));
    }
}
