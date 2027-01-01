package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.TerminalRouteResult;

import java.util.List;

/**
 * 末端路径（TSP）重算服务（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>与干线重算（{@link IRouteRecalculationService}）是两条独立链路：干线改的是
 * {@code disp_route_plan.line_id}（机构到机构，需调度确认），末端改的是
 * {@code work_pickup_dispatch_task.route_seq}（快递员手上的执行顺序，直接生效）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public interface ITerminalRouteService {

    /** 触发原因：快递员偏离计划路线（netty 判定连续轨迹点离计划走廊过远） */
    String REASON_DEVIATE = "COURIER_ROUTE_DEVIATE";

    /** 触发原因：调度手动重排 */
    String REASON_MANUAL = "MANUAL";

    /** 触发原因：调度人工拖拽调序（不是重算，不改算法来源判定） */
    String REASON_ADJUST = "MANUAL_ADJUST";

    /**
     * 重算某快递员的剩余末端路线并回写。
     *
     * <p>流程：读剩余停靠点 → 组距离矩阵 → 优先 optimizer OR-Tools，失败降级本地贪心+2opt →
     * 回写 route_seq / planned_arrive_time。带坐标的点不足 2 个时不做任何写入。</p>
     *
     * @param courierId 快递员id（sys_user.id）
     * @param reason    触发原因（{@link #REASON_DEVIATE} / {@link #REASON_MANUAL}）
     * @return 处理结论（含引擎、总里程、回写条数）
     */
    TerminalRouteResult recalculate(Long courierId, String reason);

    /**
     * 查快递员当前末端路线（按 route_seq 升序），供管理端与快递员端共用。
     *
     * @param courierId 快递员id
     * @return 停靠点列表；无数据返回空列表
     */
    List<CourierRoutePointDTO> todayRoute(Long courierId);

    /**
     * 人工调序：按调度拖拽排定的顺序回写末端路线（《109》§4.2 人工微调）。
     *
     * <p>与 {@link #recalculate} 的区别：不求解、不调 optimizer，人给什么顺序就落什么顺序；
     * 只按相邻停靠点直线距离重算 planned_arrive_time 与总里程，并把
     * {@code terminal_route_snapshot.adjusted} 置 1、algorithm 置 5。</p>
     *
     * @param courierId 快递员id
     * @param taskIds   人工排定的任务顺序（从前到后）
     * @return 处理结论（engine=MANUAL）
     */
    TerminalRouteResult adjust(Long courierId, List<Long> taskIds);
}
