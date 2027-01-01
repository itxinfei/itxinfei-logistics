package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.enums.TerminalRouteStatus;
import lombok.Data;

import java.io.Serializable;

/**
 * 末端路线重算结果（《109》§SPEC-3 / M3 缺口 6）
 *
 * <p>一次重算的处理结论：用的哪个引擎（optimizer OR-Tools 还是本地贪心兜底）、
 * 总里程、实际回写条数。调度端与快递员端的「今日路线」都按回写后的 route_seq 读，
 * 本对象只用于触发瞬间的反馈与排查。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
public class TerminalRouteResult implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 结论 */
    private TerminalRouteStatus status;

    /** 结论说明（日志/展示共用同一句人话） */
    private String message;

    /** 快递员id */
    private Long courierId;

    /** 实际参与求解的点数（有坐标的剩余任务） */
    private Integer solvedPoints;

    /** 回写成功的任务数 */
    private Integer updatedTasks;

    /** 求解引擎：OR_TOOLS / LOCAL_GREEDY */
    private String engine;

    /** 算法码：4=OR-Tools 路由求解，2=本地贪心+2opt */
    private Integer algorithm;

    /** 新顺序总行驶距离（米） */
    private Long totalMeters;

    /** 求解耗时（毫秒） */
    private Long solveDurationMs;

    public static TerminalRouteResult of(TerminalRouteStatus status, Long courierId, String message) {
        TerminalRouteResult r = new TerminalRouteResult();
        r.setStatus(status);
        r.setCourierId(courierId);
        r.setMessage(message);
        return r;
    }
}
