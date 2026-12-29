package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.OrderClassifyDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ORD-05 合单组在调度候选中的收敛器（《82》§PRD-3.1「合单对调度生效」、§PRD-7 决策 2）。
 *
 * <p>口径：合并组（{@code merge_status} = {@code merged} 的主单 + {@code split_child} 的子单）
 * 只应产生 <b>1 个运输任务</b>，任务挂全部子单。实现方式是把「子单所在分组」与「主单所在分组」
 * 并成一桶——两单即使因目的网点解析差异落进不同分组，也会被同一趟车带走，而不是各建一个任务。
 *
 * <p>不做「直接丢弃子单」的简化：子单的货量必须随车走，丢掉会让配载重量/体积凭空少一块。
 *
 * <p>纯静态工具、无副作用，便于单测；是否启用由调用方按配置 {@code waybill.merge.task.mode}
 * （默认 {@code single}）决定，本组件只负责给定映射后的并桶计算。
 */
final class MergeGroupConverger {

    /** 与 {@code WaybillSplitMergeServiceImpl.MERGE_STATUS_CHILD} 同口径（work 侧常量私有，此处镜像） */
    static final String MERGE_STATUS_SPLIT_CHILD = "split_child";

    private MergeGroupConverger() {
    }

    /**
     * 收敛结果：合并后的分组 + 被并组的数量（供调用方写日志/审计）。
     */
    static final class Outcome {
        private final Map<String, List<OrderClassifyDTO>> groups;
        private final int mergedCount;

        private Outcome(Map<String, List<OrderClassifyDTO>> groups, int mergedCount) {
            this.groups = groups;
            this.mergedCount = mergedCount;
        }

        Map<String, List<OrderClassifyDTO>> groups() {
            return groups;
        }

        int mergedCount() {
            return mergedCount;
        }
    }

    /**
     * 按合并关系收敛分组。
     *
     * <p>规则（全部满足才并组，任一不满足保持原样）：
     * ① 子运单 {@code merge_status = split_child} 且 {@code parent_id} 指向主运单；
     * ② 主运单的订单与子运单的订单<b>都在本批候选内</b>（主单不在本批无法并，留待主单自己那批调度）；
     * ③ 子、主不是同一订单（防脏数据自指）。
     *
     * @param grouped         分类后的原始分组（key = {@link OrderClassifyDTO#groupBy()}）
     * @param transportOrders 本批订单对应的运单（含 parent_id / merge_status）
     * @return 收敛后的分组；无任何可并项时返回与原 map 等值的结果（mergedCount=0）
     */
    static Outcome converge(Map<String, List<OrderClassifyDTO>> grouped,
                            List<TransportOrderDTO> transportOrders) {
        if (grouped == null || grouped.isEmpty() || transportOrders == null || transportOrders.isEmpty()) {
            return new Outcome(grouped, 0);
        }

        // 订单ID -> 分组 key（OrderDTO.id 是 oms 的 String 边界，这里转 Long）
        Map<Long, String> orderKey = new HashMap<>();
        for (Map.Entry<String, List<OrderClassifyDTO>> entry : grouped.entrySet()) {
            for (OrderClassifyDTO dto : entry.getValue()) {
                if (dto == null || dto.getOrder() == null) {
                    continue;
                }
                Long orderId = parseLong(dto.getOrder().getId());
                if (orderId != null) {
                    orderKey.putIfAbsent(orderId, entry.getKey());
                }
            }
        }
        if (orderKey.isEmpty()) {
            return new Outcome(grouped, 0);
        }

        // 运单ID -> 订单ID
        Map<Long, Long> orderByTransport = new HashMap<>();
        for (TransportOrderDTO to : transportOrders) {
            if (to != null && to.getId() != null && to.getOrderId() != null) {
                orderByTransport.putIfAbsent(to.getId(), to.getOrderId());
            }
        }

        // 子订单ID -> 主订单ID（仅收候选内互相可见的对）
        Map<Long, Long> childToMain = new LinkedHashMap<>();
        for (TransportOrderDTO to : transportOrders) {
            if (to == null || !MERGE_STATUS_SPLIT_CHILD.equals(to.getMergeStatus())
                    || to.getParentId() == null || to.getOrderId() == null) {
                continue;
            }
            Long mainOrderId = orderByTransport.get(to.getParentId());
            if (mainOrderId == null || mainOrderId.equals(to.getOrderId())) {
                continue;
            }
            if (!orderKey.containsKey(to.getOrderId()) || !orderKey.containsKey(mainOrderId)) {
                // 主单不在本批：并了也没意义（主单那批看不到子单），保持原分组
                continue;
            }
            childToMain.putIfAbsent(to.getOrderId(), mainOrderId);
        }
        if (childToMain.isEmpty()) {
            return new Outcome(grouped, 0);
        }

        // union-find：把子单分组并到主单分组
        Map<String, String> parent = new HashMap<>();
        for (String key : grouped.keySet()) {
            parent.put(key, key);
        }
        for (Map.Entry<Long, Long> e : childToMain.entrySet()) {
            String childKey = orderKey.get(e.getKey());
            String mainKey = orderKey.get(e.getValue());
            if (childKey == null || mainKey == null || childKey.equals(mainKey)) {
                continue;
            }
            union(parent, childKey, mainKey);
        }

        Map<String, List<OrderClassifyDTO>> merged = new LinkedHashMap<>();
        int mergedCount = 0;
        for (Map.Entry<String, List<OrderClassifyDTO>> entry : grouped.entrySet()) {
            String root = find(parent, entry.getKey());
            merged.computeIfAbsent(root, k -> new ArrayList<>()).addAll(entry.getValue());
        }
        for (String key : grouped.keySet()) {
            if (!key.equals(find(parent, key))) {
                mergedCount++;
            }
        }
        return new Outcome(merged, mergedCount);
    }

    private static String find(Map<String, String> parent, String key) {
        String root = key;
        while (!root.equals(parent.get(root))) {
            root = parent.get(root);
        }
        // 路径压缩
        String cur = key;
        while (!cur.equals(root)) {
            String next = parent.get(cur);
            parent.put(cur, root);
            cur = next;
        }
        return root;
    }

    private static void union(Map<String, String> parent, String a, String b) {
        String ra = find(parent, a);
        String rb = find(parent, b);
        if (!ra.equals(rb)) {
            parent.put(rb, ra);
        }
    }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
