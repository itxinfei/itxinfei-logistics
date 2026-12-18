package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.entity.TaskTransport;

import java.util.List;

/**
 * 干线运输任务表 服务类
 */
public interface ITaskTransportService extends IService<TaskTransport> {
    /**
     * 新增运输任务
     *
     * @param taskTransport 运输任务信息
     * @return 运输任务信息
     */
    TaskTransport saveTaskTransport(TaskTransport taskTransport);

    /**
     * 保存运输任务并关联运单（事务保护，保证任务和关联关系原子写入）
     *
     * @param taskTransport     运输任务信息
     * @param transportOrderIds 关联的运单ID列表
     * @return 运输任务信息
     */
    TaskTransport saveWithRelations(TaskTransport taskTransport, List<Long> transportOrderIds);

    /**
     * 更新运输任务并重新关联运单（事务保护，保证更新和关联关系原子写入）
     *
     * @param id                运输任务ID
     * @param dto               运输任务DTO
     * @param transportOrderIds 关联的运单ID列表
     * @return 是否成功
     */
    boolean updateWithRelations(Long id, TaskTransportDTO dto, List<Long> transportOrderIds);

    /**
     * 获取运输任务分页数据
     *
     * @param page     页码
     * @param pageSize 页尺寸
     * @param id       任务id
     * @param status   运输任务状态
     * @return 运输任务分页数据
     */
    IPage<TaskTransport> findByPage(Integer page, Integer pageSize, Long id, Integer status);

    /**
     * 获取运输任务列表
     *
     * @param ids    运输任务id列表
     * @param id     运输任务Id
     * @param status 运输任务状态
     * @param dto    查询条件（truckId 等）
     * @return 运输任务列表
     */
    List<TaskTransport> findAll(List<Long> ids, Long id, Integer status, TaskTransportDTO dto);

    /**
     * 更新运输任务状态 - 发车确认
     *
     * @param id 运输任务ID
     * @return 是否成功
     */
    boolean depart(Long id);

    /**
     * 更新运输任务状态 - 到达确认
     *
     * @param id 运输任务ID
     * @return 是否成功
     */
    boolean arrive(Long id);

    /**
     * 更新运输任务状态 - 交付确认
     *
     * @param id 运输任务ID
     * @return 是否成功
     */
    boolean deliver(Long id);

    /**
     * 运输任务完成后，联动更新运单和订单状态
     *
     * @param id 运输任务ID
     * @return 是否成功
     */
    boolean syncStatusOnComplete(Long id);

    /**
     * GPS 到场自动打卡（《79》卡 H-3 / TRK-04 FR-103）：车辆进入终点半径后写入实际到达时间。
     *
     * <p>与 {@link #arrive(Long)} 的区别：{@code arrive} 是"到达确认"业务动作，会推进状态机到待确认；
     * 本方法是<b>设备侧打卡</b>，只补 {@code actualArrivalTime} 与时间线留痕，<b>不推进状态、不替代 POD</b>。</p>
     *
     * @param id 运输任务ID
     * @return true=本次写入；false=任务不存在/已有到达时间/缺终点坐标（都属正常跳过）
     */
    boolean markGpsArrival(Long id);

    /**
     * 扫描"预计时效偏离"的在途任务（《79》卡 H-2 / DSP-05 ETA）。
     *
     * <p>只提供<b>数据</b>，不产生告警：告警落在轨迹域 {@code iot_alarm_record}，
     * 由 dispatch 扫描任务取本结果后调 netty 落库，保证"一个域只写自己的表"。</p>
     *
     * @param thresholdMinutes 超时阈值（分钟），计划到达时间早于 now - 阈值即算偏离
     * @param limit            单次扫描上限
     * @return 超期在途任务，按计划到达时间升序
     */
    List<TaskTransport> listEtaOverdue(long thresholdMinutes, int limit);

    /**
     * 查某登录用户名下作业单对应的车辆ID集合（C4 Step 2.1 轨迹归属，只读）。
     *
     * <p>供 itxinfei-logistics-netty 判定「这辆车的轨迹是不是这个司机本人的」：
     * 先 {@code base_truck_driver.user_id} 找到司机，再经 {@code work_driver_job} 找任务，
     * 取任务上的 {@code truck_id}。只回 ID，不回业务字段。</p>
     *
     * @param userId 当前登录用户ID
     * @return 去重后的 truck_id 列表；无则空列表
     */
    List<Long> listTruckIdsByDriverUserId(Long userId);
}
