package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.AutoDispatchResultDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.PickupDispatchTaskFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// 不要在接口上加类级 @RequestMapping（会与 fallback 同时被 MVC 注册，报 Ambiguous mapping）。
@FeignClient(value = "itxinfei-logistics-work", fallback = PickupDispatchTaskFeignFallback.class)
public interface PickupDispatchTaskFeign {
    /**
     * 新增取派件任务
     *
     * @param dto 取派件任务信息
     * @return 取派件任务信息
     */
    @PostMapping("/pickup-dispatch-task")
    TaskPickupDispatchDTO save(@RequestBody TaskPickupDispatchDTO dto);

    /**
     * 修改取派件任务
     *
     * @param id  取派件任务id
     * @param dto 取派件任务信息
     * @return 取派件任务信息
     */
    @PutMapping("/pickup-dispatch-task/{id}")
    TaskPickupDispatchDTO updateById(@PathVariable(name = "id") Long id, @RequestBody TaskPickupDispatchDTO dto);

    /**
     * 获取取派件任务分页数据
     *
     * @param dto 查询参数
     * @return 取派件分页数据
     */
    @PostMapping("/pickup-dispatch-task/page")
    PageResponse<TaskPickupDispatchDTO> findByPage(@RequestBody TaskPickupDispatchDTO dto);

    /**
     * 根据id获取取派件任务信息
     *
     * @param id 任务Id
     * @return 任务详情
     */
    @GetMapping("/pickup-dispatch-task/{id}")
    TaskPickupDispatchDTO findById(@PathVariable(name = "id") Long id);

    /**
     * 获取取派件任务列表
     *
     * @param dto 查询条件
     * @return 取派件任务列表
     */
    @PostMapping("/pickup-dispatch-task/list")
    List<TaskPickupDispatchDTO> findAll(@RequestBody TaskPickupDispatchDTO dto);

    /**
     * 根据订单id获取取派件任务信息
     *
     * @param orderId  订单Id
     * @param taskType 任务类型
     * @return 任务详情
     */
    @GetMapping("/pickup-dispatch-task/orderId/{orderId}/{taskType}")
    TaskPickupDispatchDTO findByOrderId(@PathVariable("orderId") Long orderId, @PathVariable("taskType") Integer taskType);

    /**
     * 取派任务自动派兜底（DIS-01 / D-43）
     *
     * @param limit 本轮处理上限（不传或 &lt;=0 由服务端按默认值兜底）
     * @return 本轮兜底结果统计
     */
    @PostMapping("/pickup-dispatch-task/auto-assign")
    AutoDispatchResultDTO autoAssign(@RequestParam(value = "limit", required = false, defaultValue = "200") Integer limit);

    /**
     * 抢单（DIS-01 / D-56）：快递员抢领同网点「待人工分配」任务。
     *
     * <p>返回 {@code Result}：code=0 成功（data 为抢单后的任务）；code=400 业务拒绝
     * （任务已被抢走/跨网点/非待人工分配/抢单开关关闭），msg 直接可展示给快递员。</p>
     *
     * @param id        任务id
     * @param courierId 抢单快递员（由 BFF 从登录态取得，不接受前端传入）
     * @param orgId     快递员所属网点（由 BFF 从登录态取得）
     * @return Result（data=抢单后的 TaskPickupDispatchDTO）
     */
    @PostMapping("/pickup-dispatch-task/{id}/grab")
    Result grabTask(@PathVariable("id") Long id,
                    @RequestParam("courierId") Long courierId,
                    @RequestParam("orgId") Long orgId);
}
