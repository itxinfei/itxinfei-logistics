package com.itxinfei.logistics.service.loadplan;

/**
 * 运输任务改派挂起标志服务（《85》批 15/16 · CAP-02 车辆司机状态联动）
 *
 * <p>消费侧语义：车辆故障/停用、司机下班/停用 → 把该对象当前承载的任务打上
 * 「改派待处理」标志（{@code reassign_pending}=1 + {@code pause_reason}），
 * 等待调度人工或自动接管；恢复类事件（解除故障/启用/上班）→ 清除标志。</p>
 *
 * <p>本服务<b>不做改派决策</b>：选备用车、留痕、异常单都在 dispatch 编排层，
 * 这里只负责把「这辆车/这个人的活先挂起来」这件事做干净（幂等、可恢复）。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
public interface ITransportTaskReassignFlagService {

    /** 按车辆挂起：返回受影响任务数 */
    int pauseByTruck(Long truckId, String reason);

    /** 按车辆恢复：返回受影响任务数 */
    int resumeByTruck(Long truckId);

    /**
     * 按司机挂起。
     *
     * @param truckIdHint 发布方已知的当前绑定车（有则优先按车定位，省去反查）
     */
    int pauseByDriver(Long driverId, Long truckIdHint, String reason);

    /** 按司机恢复：返回受影响任务数 */
    int resumeByDriver(Long driverId);
}
