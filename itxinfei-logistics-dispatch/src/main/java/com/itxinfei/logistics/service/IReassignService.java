package com.itxinfei.logistics.service;

/**
 * 自动改派编排服务（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>消费 base 发布的车辆/司机状态事件，按「货物一旦上车，系统不做无声换车」的口径决定动作：</p>
 * <ul>
 *   <li><b>车辆故障/停用</b>：方案 DRAFT/CONFIRMED 且任务未发车 → 复用配载门禁选备用车自动改绑；
 *       任务在途或方案已装车 → 不自动换车，登记调度异常单转人工（work 侧已挂起）。</li>
 *   <li><b>司机离岗/停用</b>：未发车 → 优先同车换人，其次同线路换车换人；
 *       在途随车无法换人 → 不动，work 侧宽限到期由扫描任务转人工。</li>
 * </ul>
 *
 * <p>留痕由 work 改派入口统一写（{@code TYPE_REASSIGN}），本服务不重复留痕；
 * 所有远程失败一律转人工，不阻塞、不静默成功。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface IReassignService {

    /**
     * 车辆维度自动改派。
     *
     * @param truckId 故障/停用的车辆ID
     * @param reason  事件原因（自由文本，用于异常单与改派补充说明）
     * @return 实际处理的任务数（含转人工）
     */
    int reassignByTruck(Long truckId, String reason);

    /**
     * 司机维度自动改派。
     *
     * @param driverId   离岗/停用的司机ID
     * @param truckIdHint 事件携带的车辆线索（可空，仅用于日志定位）
     * @param reason     事件原因（自由文本）
     * @return 实际处理的任务数（含转人工）
     */
    int reassignByDriver(Long driverId, Long truckIdHint, String reason);
}
