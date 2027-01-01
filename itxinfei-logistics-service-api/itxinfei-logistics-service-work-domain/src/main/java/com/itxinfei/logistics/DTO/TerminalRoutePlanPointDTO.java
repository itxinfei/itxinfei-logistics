package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 末端路线回写项（《109》§4.3 / 末端 TSP 重算）。
 *
 * <p>用途：dispatch 求解出新的末端顺序后，按 taskId 逐条回写
 * {@code work_pickup_dispatch_task.route_seq} 与 {@code planned_arrive_time}。</p>
 *
 * <p>只做「顺序 + 预计到达」两个字段，不携带任务状态/签收状态——
 * 回写走独立内部端点，不进 updateById 的状态流转校验，避免把「改路线」
 * 误判成「改任务状态」。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
public class TerminalRoutePlanPointDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 取派件任务id */
    private Long taskId;

    /** 新的末端路线顺序号（1起，连续） */
    private Integer seq;

    /** 按新顺序推算的预计到达时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime plannedArriveTime;
}
