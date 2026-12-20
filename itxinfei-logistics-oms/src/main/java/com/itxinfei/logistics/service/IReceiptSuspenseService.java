package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.ReceiptSuspense;

/**
 * 回单缺失挂账清单服务（FEAT-028）
 */
public interface IReceiptSuspenseService extends IService<ReceiptSuspense> {

    /**
     * 是否存在仍阻断结算的挂账（status=待补传 且 settle_blocked=1）。
     * 结算统一守卫入口：MQ 交付事件与同步状态更新两条触发路径都经此判定。
     */
    boolean hasBlocking(Long orderId);

    /**
     * 登记回单缺失挂账（幂等：order_id + reason 唯一）。
     *
     * @return 落库记录；重复登记返回既有记录
     */
    ReceiptSuspense register(Long orderId, Long transportTaskId, Long operatorId, String remark);

    /**
     * 挂账分页（管理端导出/处理用）
     */
    Page<ReceiptSuspense> page(Integer page, Integer pageSize, Long status, Long orderId, String reason);

    /**
     * 处理挂账：置为已补传/已核销并解除结算阻断。
     *
     * @return 影响行数
     */
    int handle(Long id, Integer status, String fileUrl, String remark, Long operatorId);
}
