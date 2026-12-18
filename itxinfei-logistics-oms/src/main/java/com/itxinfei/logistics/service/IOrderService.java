package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.entity.Order;
import java.util.List;
import java.util.Map;
/**
 * 订单
 */
public interface IOrderService extends IService<Order> {
    /**
     * 新增订单
     *
     * @param order 订单信息
     * @return 订单信息
     */
    Order saveOrder(Order order);

    /**
     * 下单（含计费、落库、货物明细，事务），页面录单与批量导入共用同一下单口径（FEAT-002）。
     *
     * <p>幂等：{@code externalNo} 非空且同租户已存在同外部单号订单时，直接返回既有订单，不重复建单；
     * 并发下唯一键冲突同样回读既有订单返回。</p>
     *
     * @param orderDTO 订单数据
     * @return 订单 DTO（既有可能为 null：参数不全/计费失败）
     */
    OrderDTO placeOrder(OrderDTO orderDTO);

    /**
     * 按外部单号查订单（同租户；FEAT-002 幂等判定用）。
     *
     * @param externalNo 外部单号
     * @return 订单；不存在或入参为空返回 null
     */
    Order getByExternalNo(String externalNo);

    /**
     * 获取订单分页数据
     *
     * @param page     页码
     * @param pageSize 页尺寸
     * @param order    查询条件
     * @return 订单分页数据
     */
    IPage<Order> findByPage(Integer page, Integer pageSize, Order order);

    /**
     * 获取订单列表
     *
     * @param ids 订单id列表
     * @return 订单列表
     */
    List<Order> findAll(List<Long> ids);

    /**
     * 获取订单分页数据 客户端使用
     *
     * @return 订单分页数据
     */
    IPage<Order> pageLikeForCustomer(OrderSearchDTO orderSearchDTO);

    /**
     * 计算订单价格
     * @param orderDTO
     * @return
     */
    public Map calculateAmount(OrderDTO orderDTO);

    /**
     * 取消订单：置为已取消(12)并记录取消原因/时间。
     * 状态流转合法性复用 {@link #updateById(Order)} 内嵌矩阵校验，不另写状态机。
     *
     * @param id     订单id
     * @param reason 取消原因
     * @return 是否成功；订单不存在或当前状态不允许取消返回 false
     */
    boolean cancel(Long id, String reason);

    /**
     * 入自提点标记（VLG-03 批2）：校验自提件与状态后写 pickup_arrive_time / pickup_operator_id。
     * 订单状态不推进；幂等。详见 OrderServiceImpl#markPickupArrive。
     *
     * @param orderId    订单id（String 遗留口径）
     * @param operatorId 操作员ID（sys_user.id）
     */
    void markPickupArrive(String orderId, String operatorId);

    /**
     * 自取核销（VLG-03 批3）：已入库的自提件由客户确认取件，订单 9→10，写 pickup_verify_time / pickup_verifier_id。
     * 复用状态机校验与签收后结算；已签收则幂等返回。详见 OrderServiceImpl#verifyPickupArrive。
     *
     * @param orderId    订单id（String 遗留口径）
     * @param verifierId 核销人ID（sys_user.id）
     * @param pickupCode 取件码（入库时生成，须一致；VLG-03 补强）
     */
    void verifyPickupArrive(String orderId, String verifierId, String pickupCode);

    /**
     * 妥投状态写入（C2 / SIG-006 内部端点）：把订单推进到 已签收(10)/拒收(11)。
     *
     * <p>供 itxinfei-logistics-work 的签收编排调用（BFF 不再自己跨服务写订单）：
     * 先按需补「派送中(9)」中间态，再写终态；复用 {@link #updateById(Order)} 的状态机与签收结算。</p>
     *
     * <p>幂等：已到本次目标终态直接返回成功。
     * 不可重试的非法态（已签收/已拒收/已取消）抛 {@code XfException(code=409)}，
     * 由调用方直接判定失败，不做补偿重试。</p>
     *
     * @param orderId 订单id（String 遗留口径）
     * @param signed  true=签收(10)，false=拒收(11)
     */
    void signForDelivery(String orderId, boolean signed);
}
