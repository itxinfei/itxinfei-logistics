/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入行写入器
 */
package com.itxinfei.logistics.service.orderimport;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.service.IOrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 批量导入的单行建单器（FEAT-002）。
 *
 * <p>单独成类的原因：Spring 的 {@code @Transactional} 只在「跨 Bean 调用」时生效，
 * 同类内自调用不走代理。导入要求「逐行独立事务」——某一行失败只回滚这一行，
 * 前面已成功的行必须保留（验收：50 行导 49 成功 1 失败），所以把建单放到独立 Bean 的
 * REQUIRES_NEW 方法上，由 {@link OrderImportServiceImpl} 逐行调用。</p>
 */
@Service
public class OrderImportRowWriter {

    @Autowired
    private IOrderService orderService;

    /**
     * 独立事务建一行订单；失败抛异常由调用方捕获并记入错误表。
     *
     * @param orderDTO 订单数据
     * @return 落库后的订单 DTO
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public OrderDTO placeOne(OrderDTO orderDTO) {
        return orderService.placeOrder(orderDTO);
    }
}
