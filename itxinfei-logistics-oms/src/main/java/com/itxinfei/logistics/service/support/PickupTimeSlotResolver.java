package com.itxinfei.logistics.service.support;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.SysDictItem;
import com.itxinfei.logistics.mapper.SysDictItemMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 取件时段归一（卡 A-2 / C24，用户 2026-12-29 拍板 o1：自由时间窗 + 字典归一）。
 *
 * <p>下单/改单仍允许自由输入 {@code pickupStartTime/pickupEndTime}（HH:mm），
 * 本服务按字典 {@code pickup_time_slot} 的档位做交集匹配：命中多档取 {@code sort_value}
 * 最小者；字典无任何启用档位时降级放行（warn，返回 null，不收时段费）；
 * 字典已配置但无任一档位命中 → 抛 400 拒绝下单。</p>
 *
 * <p>交集判定用「距午夜分钟数」比较，避免 21-24 档的 24:00 边界被 LocalTime 表示成
 * 23:59:59.999... 而漏判。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Slf4j
@Component
public class PickupTimeSlotResolver {

    /** 字典 code：取件时段 */
    public static final String DICT_CODE = "pickup_time_slot";

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    @Autowired
    private SysDictItemMapper sysDictItemMapper;

    /**
     * 归一取件时段。
     *
     * @param startTime 取件开始 HH:mm（可空）
     * @param endTime   取件结束 HH:mm（可空）
     * @return 命中的字典 value（如 {@code 08-10}）；未选时段或字典缺失返回 null
     * @throws XfException 只有一个时间、格式非法、结束不晚于开始、或无档位命中（400）
     */
    public String resolve(String startTime, String endTime) {
        String start = StringUtils.trimToNull(startTime);
        String end = StringUtils.trimToNull(endTime);
        if (start == null && end == null) {
            return null;
        }
        if (start == null || end == null) {
            throw new XfException("取件时段的开始与结束时间须成对出现", 400);
        }
        Integer startMinutes = parseMinutes(start);
        Integer endMinutes = parseMinutes(end);
        if (startMinutes == null || endMinutes == null) {
            throw new XfException("取件时间格式非法（应为 HH:mm）：" + start + "/" + end, 400);
        }
        if (endMinutes <= startMinutes) {
            throw new XfException("取件时段结束时间须晚于开始时间", 400);
        }

        List<SysDictItem> slots = sysDictItemMapper.listEnabledByDictCode(DICT_CODE);
        if (slots == null || slots.isEmpty()) {
            // 字典未配置：fail-open 放行，只是不收时段费（费率为独立表，同样查不到即跳过）
            log.warn("[取件时段] 字典 {} 未配置启用档位，本次降级放行（不收时段费）", DICT_CODE);
            return null;
        }
        // SQL 已按 sort_value 升序，首个命中的即优先级最高者
        for (SysDictItem slot : slots) {
            int[] range = parseSlotMinutes(slot.getValue());
            if (range == null) {
                log.warn("[取件时段] 字典档位 value 无法解析，跳过：value={}", slot.getValue());
                continue;
            }
            // 窗口 [start, end) 与档位 [range[0], range[1]) 有交集：start < b && a < end
            if (startMinutes < range[1] && range[0] < endMinutes) {
                return slot.getValue();
            }
        }
        throw new XfException("取件时间不在可选时段内：" + start + "-" + end, 400);
    }

    /** 解析 HH:mm 为距午夜分钟数；null 表示格式非法 */
    private static Integer parseMinutes(String value) {
        try {
            LocalTime time = LocalTime.parse(value, HM);
            return time.getHour() * 60 + time.getMinute();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 解析字典档位 value（{@code HH-HH}，如 08-10）为 [{@code fromMinutes}, {@code toMinutes}]。
     * 24 点表示为 1440，便于 21-24 档参与交集运算。null 表示无法解析。
     */
    private static int[] parseSlotMinutes(String slotValue) {
        if (StringUtils.isBlank(slotValue)) {
            return null;
        }
        String[] parts = slotValue.trim().split("-");
        if (parts.length != 2) {
            return null;
        }
        Integer from = parseSlotBoundary(parts[0]);
        Integer to = parseSlotBoundary(parts[1]);
        if (from == null || to == null || to <= from) {
            return null;
        }
        return new int[]{from, to};
    }

    /** 档位边界支持 HH 或 HH:mm；24:00 记为 1440 */
    private static Integer parseSlotBoundary(String text) {
        String v = text.trim();
        try {
            if (v.contains(":")) {
                LocalTime time = LocalTime.parse(v, HM);
                return time.getHour() * 60 + time.getMinute();
            }
            int hour = Integer.parseInt(v);
            if (hour == 24) {
                return 1440;
            }
            if (hour >= 0 && hour < 24) {
                return hour * 60;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }
}
