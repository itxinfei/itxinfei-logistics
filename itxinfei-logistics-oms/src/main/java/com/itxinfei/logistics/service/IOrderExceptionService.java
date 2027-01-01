package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.OrderException;

import java.util.Map;

/**
 * 订单异常记录服务（ORD-04）
 */
public interface IOrderExceptionService extends IService<OrderException> {

    /**
     * 登记订单异常（不改变订单本体状态，仅挂载异常标记）
     *
     * @param orderId       订单ID
     * @param exceptionType 异常类型：1滞留 2破损 3退回 4其他
     * @param description   异常描述
     * @param operatorId    操作人ID（登录态）
     * @return 登记成功的异常记录
     * @throws IllegalArgumentException 订单不存在或参数非法
     */
    OrderException register(Long orderId, Integer exceptionType, String description, Long operatorId);

    /**
     * 处理异常（待处理→已处理，留痕处理人/时间）
     *
     * @param id           异常记录ID
     * @param handleResult 处理结果
     * @param operatorName 处理人（登录名）
     * @return 是否处理成功；记录不存在或已处理时返回 false
     */
    boolean handle(Long id, String handleResult, String operatorName);

    /**
     * 分页查询
     *
     * @param page          页码
     * @param pageSize      页尺寸
     * @param orderId       订单ID（精确，可空）
     * @param exceptionType 异常类型（可空）
     * @param handleStatus  处理状态（可空）
     * @return 分页结果
     */
    IPage<OrderException> findByPage(Integer page, Integer pageSize, Long orderId,
                                     Integer exceptionType, Integer handleStatus);

    /**
     * 查询订单当前状态与状态机允许流转到的下一状态列表（ORD-04 人工干预前置查询）。
     * 中文状态名由后端统一返回，前端不硬编码状态数字。
     *
     * @param orderId 订单ID
     * @return {orderId, currentStatus, currentStatusName, allowed:[{code,name}]}
     * @throws IllegalArgumentException 订单ID为空或订单不存在
     */
    Map<String, Object> allowedTransitions(Long orderId);

    /**
     * 人工干预流转：按状态机校验目标状态合法后推进订单状态，并在异常记录上留痕
     * （原状态→目标状态、原因、操作人、时间），同时把异常记录置为已处理。
     * 目标状态只允许 {@code OrderStatusTransitions} 中的合法下一状态，不新增订单状态码。
     *
     * @param id           异常记录ID
     * @param targetStatus 目标订单状态（OrderStatus code 1~12）
     * @param reason       干预原因（必填，≤500字）
     * @param operatorId   操作人ID（登录态）
     * @param operatorName 操作人账号名（登录态）
     * @return 更新后的异常记录
     * @throws IllegalArgumentException 参数非法、记录/订单不存在、已处理、状态流转非法
     */
    OrderException intervene(Long id, Integer targetStatus, String reason, Long operatorId, String operatorName);
}
