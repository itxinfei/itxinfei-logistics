package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.StayLoadContextQuery;
import com.itxinfei.logistics.DTO.StayLoadWindowResult;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 停留点装卸货上下文服务（《93》§SPEC-3.6 / M7 第二批）。
 *
 * <p>把 work 域的运输任务相位与 auth 域（经 OrgFeign）的网点坐标收敛成一次批量查询，
 * 供 netty 在线识别与 base 夜间回填共用同一份取数口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface IStayLoadContextService {

    /**
     * 批量解析窗口的装/卸候选与站点覆盖。
     *
     * @param query 查询条件（租户/车辆/窗口），由调用方保证合法
     * @return 与 query.windows() 顺序一一对应的结果，永不为 null
     */
    List<StayLoadWindowResult> loadContext(StayLoadContextQuery query);

    /**
     * 窗口时间解析唯一入口：{@code yyyy-MM-dd HH:mm:ss}（项目既有口径）。
     *
     * <p>控制器校验与服务层取数共用本方法，避免两处格式分叉。</p>
     *
     * @param value 时间字符串
     * @return 解析结果；空白或非法返回 null
     */
    static LocalDateTime parseWindowTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return LocalDateTime.parse(text, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }
}
