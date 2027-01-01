package com.itxinfei.logistics.service.statesync;

import java.util.List;

/**
 * 跨端状态联动统一入口（替代散落的 Controller/Service 里的 OrderFeign/TransportOrderFeign 状态回写）。
 *
 * <p>《09-多端数据打通与统一领域模型》§3.3 要求：状态变更 → 联动对方状态的同步逻辑收口到一个组件。
 * 此前散落 3 处：CargoController.depart（司机提货→Order=6）、TaskTransportServiceImpl.syncStatusOnComplete
 * （司机交付→运单=4/Order=7）、CourierController.delivered（妥投→运单=10/Order=10/11）。</p>
 *
 * <p>语义化方法名，每个方法对应一个业务触发点；内部统一 Feign 调用、错误处理、指标打点口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
public interface StateSyncService {

    /**
     * 司机提货（depart）后跨端联动：
     * Order 状态 → IN_TRANSIT(6)，currentAgencyId 置为起始机构。
     *
     * @param transportOrderIds 本次提货涉及的运单 ID 列表
     * @param startOrgId        起始机构 ID（可为 null）
     * @return 联动结果（成功/失败明细）
     */
    StateSyncResult onDriverDepart(List<Long> transportOrderIds, Long startOrgId);

    /**
     * 运输任务完成（deliver）后跨端联动：
     * 运单 → ARRIVED_END(4) + SCHEDULED(3)；Order → OUTLETS_EX_WAREHOUSE(7)。
     *
     * <p>仅"全部到达终点网点"的场景调用。中转网点到达由 BFF 层区分后写
     * OUTLETS_WAREHOUSE(4) + ARRIVED——那种逻辑属于端点业务编排，不进统一组件。</p>
     *
     * @param transportOrderIds 本次完成涉及的运单 ID 列表
     * @return 联动结果（成功/失败明细）
     */
    StateSyncResult onTransportTaskComplete(List<Long> transportOrderIds);

    /**
     * 快递员妥投/拒收后跨端联动：
     * 运单 → RECEIVED(5) 或 REJECTED(6)；Order → RECEIVED(10) 或 REJECTION(11)。
     *
     * <p>派送任务本身的状态更新（COMPLETED + 签收凭证）属于 courier BFF 私域，
     * 不在此处。</p>
     *
     * @param transportOrderId 运单 ID
     * @param received         true=签收(RECEIVED)，false=拒收(REJECTION)
     * @return 联动结果（成功/失败明细）
     */
    StateSyncResult onCourierDelivered(Long transportOrderId, boolean received);
}
