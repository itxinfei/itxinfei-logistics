package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 末端路线人工调序请求（《109》§4.2 人工微调拖拽）。
 *
 * <p>管理端把当前顺序拖成新顺序后，提交该快递员的任务 id 列表（从前到后）。
 * 服务端按列表落 {@code route_seq} 1..n，未列出的剩余任务按原顺序补在末尾；
 * 列表里出现不属于该快递员的任务 id 时整单拒绝，不做静默跳过。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
public class TerminalRouteAdjustRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 快递员id（sys_user.id，必填） */
    private Long courierId;

    /** 人工排定的任务id顺序（从前到后，必填，不可为空列表） */
    private List<Long> taskIds;
}
