package com.itxinfei.logistics.track;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.common.gps.StayTypeEnum;
import com.itxinfei.logistics.enums.OrderStatus;
import org.apache.commons.lang3.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 全链路轨迹聚合器（《112》§SPEC-2.3 / §SPEC-3.2，v1）——客户侧与管理端共用的唯一实现。
 *
 * <p>输入是「已取到的原始行」：订单 DTO（oms_order 现态）+ 停留点行（netty staysByOrder）
 * + GPS 点行（netty byTasks）；输出 {@link TrackFullVO}。取数（Feign/降级/埋点）由各 BFF
 * 自己负责，本器只做纯聚合，便于单测与两端口径一致。</p>
 *
 * <p>顺序：业务时间线节点（下单/到自提点/核销/取消）→ 停留点（duration ≥ 30min 才入链）
 * → GPS 点，最后按时间升序合并（规格 Step4「mergeByTime」）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
public final class TrackAssembler {

    /**
     * 停留点入全链路里程碑的时长门槛（《93》§SPEC-3.7 规则1：duration ≥ 30min）。
     * 短于该时长的停留（等红灯、短休）不进链路，避免时间线被噪声淹没。
     */
    public static final long MIN_STAY_SECONDS = 1800L;

    private TrackAssembler() {
    }

    /**
     * 聚合成一条全链路轨迹。
     *
     * @param order     订单现态（不做归属校验，判权由调用方 BFF 负责）
     * @param stayRows  停留点原始行（可空；调用方按 orderNo 取，orderNo 为空时传空表）
     * @param gpsPoints GPS 点原始行（可空；无运输任务时传空表）
     */
    public static TrackFullVO assemble(OrderDTO order, List<?> stayRows, List<?> gpsPoints) {
        return assemble(order, stayRows, gpsPoints, null);
    }

    /**
     * 聚合成一条全链路轨迹（含末端节点）。
     *
     * @param order            订单现态（不做归属校验，判权由调用方 BFF 负责）
     * @param stayRows         停留点原始行（可空；调用方按 orderNo 取，orderNo 为空时传空表）
     * @param gpsPoints        GPS 点原始行（可空；无运输任务时传空表）
     * @param outletArrivedRows 末端「网点入库」原始行（可空；M7 批次11）。调用方取该单最后一次进入
     *                          状态 4（OUTLETS_WAREHOUSE）的时间，并拼上网点名称/层级/坐标传入；
     *                          聚合器只做纯拼接，不查库、不推断层级。约定键：
     *                          {@code changeTime}（String 或 LocalDateTime）、{@code outletName}、
     *                          {@code level}（1县级 2镇级 3村级，可空）、{@code lng}/{@code lat}（WGS84）
     */
    public static TrackFullVO assemble(OrderDTO order, List<?> stayRows, List<?> gpsPoints,
                                       List<?> outletArrivedRows) {
        List<TrackNodeVO> nodes = new ArrayList<>();

        // 1) 业务时间线节点：现网可取的时间字段（无坐标，进时间线不上图）
        addMilestone(nodes, TrackNodeType.ORDER_CREATED, order.getCreateTime(), "已下单", order.getOrderNo());
        addMilestone(nodes, TrackNodeType.OUTLET_ARRIVED, order.getPickupArriveTime(), "已到自提点", null);
        addMilestone(nodes, TrackNodeType.DELIVERED, order.getPickupVerifyTime(), "已核销签收", null);
        if (order.getStatus() != null && order.getStatus().equals(OrderStatus.CANCELLED.getCode())) {
            addMilestone(nodes, TrackNodeType.CANCELLED, order.getCancelTime(), "已取消", order.getCancelReason());
        }

        // 2) 停留点（M7 §SPEC-3.7：duration ≥ 30min 才作为里程碑入链）
        appendStayNodes(nodes, stayRows);

        // 3) GPS 轨迹点
        appendGpsNodes(nodes, gpsPoints);

        // 4) 末端节点：到网点入库（《112》§SPEC-2.2 OUTLETS_WAREHOUSE → OUTLET_ARRIVED）
        appendOutletArrivedNodes(nodes, outletArrivedRows);

        // 5) 时间升序合并（时间为空的排最后，保证 currentNodeIndex 指向最新的有效节点）
        nodes.sort(Comparator.comparing(TrackNodeVO::time, Comparator.nullsLast(Comparator.naturalOrder())));
        int currentIndex = nodes.isEmpty() ? -1 : nodes.size() - 1;

        String orderId = order.getId() == null ? null : String.valueOf(order.getId());
        return new TrackFullVO(orderId, order.getOrderNo(), order.getStatus(),
                OrderStatus.labelOf(order.getStatus()), nodes, currentIndex);
    }

    /** 加入时间线节点（时间为空则跳过——没有时间的节点进不了时间线） */
    private static void addMilestone(List<TrackNodeVO> nodes, TrackNodeType type, LocalDateTime time,
                                     String label, String subLabel) {
        if (time == null) {
            return;
        }
        nodes.add(new TrackNodeVO(type.name(), time, null, null, label, subLabel));
    }

    /** 追加上停留点节点（调用方已做失败降级；这里只按门槛过滤 + 组文案） */
    private static void appendStayNodes(List<TrackNodeVO> nodes, List<?> stays) {
        if (stays == null || stays.isEmpty()) {
            return;
        }
        for (Object item : stays) {
            if (!(item instanceof Map<?, ?> stay)) {
                continue;
            }
            Long duration = asLong(stay.get("durationSeconds"));
            if (duration == null || duration < MIN_STAY_SECONDS) {
                continue;
            }
            String stayType = asString(stay.get("stayType"));
            nodes.add(new TrackNodeVO(TrackNodeType.STAY.name(), parseTime(stay.get("startTime")),
                    asDouble(stay.get("centerLng")), asDouble(stay.get("centerLat")),
                    "停留·" + StayTypeEnum.ofName(stayType).getDescription() + " " + formatDuration(duration),
                    null));
        }
    }

    /** 追加 GPS 轨迹点节点（调用方已做失败降级） */
    private static void appendGpsNodes(List<TrackNodeVO> nodes, List<?> points) {
        if (points == null || points.isEmpty()) {
            return;
        }
        for (Object item : points) {
            if (!(item instanceof Map<?, ?> point)) {
                continue;
            }
            LocalDateTime time = parseTime(point.get("reportTime"));
            if (time == null) {
                time = parseTime(point.get("time"));
            }
            Double lng = asDouble(point.get("lng"));
            if (lng == null) {
                lng = asDouble(point.get("longitude"));
            }
            Double lat = asDouble(point.get("lat"));
            if (lat == null) {
                lat = asDouble(point.get("latitude"));
            }
            nodes.add(new TrackNodeVO(TrackNodeType.GPS_POINT.name(), time, lng, lat, null, null));
        }
    }

    /**
     * 追加上末端节点（M7 批次11）。
     *
     * <p>调用方已按「最后一次进入状态 4」挑好行并拼上网点信息；这里只做字段提取与文案拼装。
     * 层级缺失或为其它值时只出「已到网点」，<b>不编造</b>县级/镇级/村级——现网 sys_org.level
     * 覆盖不全（dev 库被订单引用的 29 个组织里 15 个为 NULL），宁可少一层信息也不给错口径。</p>
     */
    private static void appendOutletArrivedNodes(List<TrackNodeVO> nodes, List<?> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> row)) {
                continue;
            }
            // 与业务里程碑同口径：没有时间的节点进不了时间线，直接跳过
            LocalDateTime time = parseTime(row.get("changeTime"));
            if (time == null) {
                continue;
            }
            String outletName = asString(row.get("outletName"));
            nodes.add(new TrackNodeVO(TrackNodeType.OUTLET_ARRIVED.name(),
                    time,
                    asDouble(row.get("lng")), asDouble(row.get("lat")),
                    outletLevelLabel(asLong(row.get("level"))), outletName));
        }
    }

    /** 末端节点文案：level 1/2/3 → 已到县/镇/村网点；其余（含缺失）→ 已到网点 */
    private static String outletLevelLabel(Long level) {
        if (level != null) {
            switch (level.intValue()) {
                case 1:
                    return "已到县网点";
                case 2:
                    return "已到镇网点";
                case 3:
                    return "已到村网点";
                default:
                    break;
            }
        }
        return "已到网点";
    }

    /** 停留点时长文案：「45分钟」/「2小时10分」/「3小时” */
    private static String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        if (hours <= 0) {
            return minutes + "分钟";
        }
        return minutes == 0 ? hours + "小时" : hours + "小时" + minutes + "分";
    }

    /** 下游时间字段解析：兼容 ISO（Jackson 默认）与 "yyyy-MM-dd HH:mm:ss"（含可选毫秒） */
    private static LocalDateTime parseTime(Object value) {
        String text = asString(value);
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.trim();
        List<DateTimeFormatter> formatters = List.of(
                DateTimeFormatter.ISO_LOCAL_DATE_TIME,
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        for (DateTimeFormatter formatter : formatters) {
            try {
                return LocalDateTime.parse(normalized, formatter);
            } catch (Exception ignored) {
                // 换上一种格式再试
            }
        }
        return null;
    }

    private static Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Double asDouble(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return StringUtils.isBlank(text) ? null : text;
    }
}
