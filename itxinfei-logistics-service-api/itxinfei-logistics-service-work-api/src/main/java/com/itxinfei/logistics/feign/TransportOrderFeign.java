package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.TransportOrderSearchDTO;
import com.itxinfei.logistics.DTO.TransportSplitMergeLogDTO;
import com.itxinfei.logistics.DTO.WaybillMergeDTO;
import com.itxinfei.logistics.DTO.WaybillSplitDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.TransportOrderFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 运单相关Api
 *
 * @author itxinfei（心飞为你飞）
 */
// 不要在接口上加类级 @RequestMapping（会与 fallback 同时被 MVC 注册，报 Ambiguous mapping）。
@FeignClient(value = "itxinfei-logistics-work", fallback = TransportOrderFeignFallback.class)
public interface TransportOrderFeign {
    /**
     * 新增运单
     *
     * @param dto 运单信息
     * @return 运单信息
     */
    @PostMapping("/transport-order")
    TransportOrderDTO save(@RequestBody TransportOrderDTO dto);

    /**
     * 修改运单信息
     *
     * @param id  运单id
     * @param dto 运单信息
     * @return 运单信息
     */
    @PutMapping("/transport-order/{id}")
    TransportOrderDTO updateById(@PathVariable(name = "id") Long id, @RequestBody TransportOrderDTO dto);

    /**
     * 获取运单分页数据
     *
     * @param page             页码
     * @param pageSize         页尺寸
     * @param orderId          订单ID
     * @param status           运单状态(1.新建 2.已装车，发往x转运中心 3.到达 4.到达终端网点)
     * @param schedulingStatus 调度状态调度状态(1.待调度2.未匹配线路3.已调度)
     * @return 运单分页数据
     */
    @GetMapping("/transport-order/page")
    PageResponse<TransportOrderDTO> findByPage(@RequestParam(name = "page") Integer page,
                                               @RequestParam(name = "pageSize") Integer pageSize,
                                               @RequestParam(name = "orderId", required = false) Long orderId,
                                               @RequestParam(name = "status", required = false) Integer status,
                                               @RequestParam(name = "schedulingStatus", required = false) Integer schedulingStatus);

    /**
     * 根据id获取运单信息
     *
     * @param id 运单id
     * @return 运单信息
     */
    @GetMapping("/transport-order/{id}")
    TransportOrderDTO findById(@PathVariable(name = "id") Long id);

    /**
     * 根据订单id获取运单信息
     *
     * @param orderId 订单id
     * @return 运单信息
     */
    @GetMapping("/transport-order/orderId/{orderId}")
    TransportOrderDTO findByOrderId(@PathVariable(name = "orderId") Long orderId);

    /**
     * 根据多个订单id批量获取运单信息
     *
     * @param ids 订单id集合
     * @return 运单集合
     */
    @GetMapping("/transport-order/orderIds")
    List<TransportOrderDTO> findByOrderIds(@RequestParam(name = "ids", required = false) List<Long> ids);

    /**
     * 根据多个参数获取运单信息
     *
     * @param transportOrderSearchDTO 查询条件
     * @return 运单集合
     */
    @PostMapping("/transport-order/list")
    List<TransportOrderDTO> list(@RequestBody TransportOrderSearchDTO transportOrderSearchDTO);

    /**
     * 根据多个运单id批量获取运单信息（StateSync 批量状态联动用，替代逐条 findById）
     *
     * @param ids 运单id集合
     * @return 运单集合
     */
    @GetMapping("/transport-order/ids")
    List<TransportOrderDTO> listByIds(@RequestParam(name = "ids", required = false) List<Long> ids);

    /**
     * 合单：多个待调度运单归入主单（ORD-05）
     *
     * @param mergeDTO 合单入参（mainId + childIds）
     * @return 操作结果（code=0 成功）
     */
    @PostMapping("/waybill-split-merge/merge")
    Result mergeWaybills(@RequestBody WaybillMergeDTO mergeDTO);

    /**
     * 拆单：解除合并组，组内全部还原 normal（ORD-05）
     *
     * @param mainId 主运单ID
     * @return 操作结果（code=0 成功）
     */
    @PostMapping("/waybill-split-merge/{mainId}/split")
    Result splitWaybills(@PathVariable(name = "mainId") Long mainId);

    /**
     * 拆件（一单多运单，ORD-05）：一张待调度运单拆成 N 张子运单
     *
     * @param id       父运单ID
     * @param splitDTO 子单明细（件数/重量）与原因
     * @return 操作结果（code=0 成功，data=新建子运单列表；校验不通过 code=400）
     */
    @PostMapping("/transport-order/{id}/split")
    Result splitOrder(@PathVariable(name = "id") Long id, @RequestBody WaybillSplitDTO splitDTO);

    /**
     * 拆合留痕分页（ORD-05）
     *
     * @param page     页码（1 起）
     * @param pageSize 页尺寸
     * @return 留痕分页（时间倒序）
     */
    @GetMapping("/waybill-split-merge/log")
    PageResponse<TransportSplitMergeLogDTO> pageSplitMergeLog(@RequestParam(name = "page") Integer page,
                                                              @RequestParam(name = "pageSize") Integer pageSize);
}
