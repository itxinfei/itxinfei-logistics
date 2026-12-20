package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 人工排线生成入参（FEAT-006）
 *
 * <p>orderIds 为 oms_order.id 字符串集合（oms 侧仍是 String 协议，落库点转 Long）；
 * lineId 可空，空时按起始网点首条启用线路自动匹配。</p>
 */
@Data
public class RoutePlanGenerateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 订单id列表（oms_order.id）
     */
    private List<String> orderIds;

    /**
     * 运输线路id（base_transport_line.id；空=自动匹配）
     */
    private String lineId;

    /**
     * 备注
     */
    private String remark;
}
