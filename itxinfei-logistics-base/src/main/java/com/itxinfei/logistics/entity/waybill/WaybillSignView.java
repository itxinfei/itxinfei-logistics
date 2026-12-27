package com.itxinfei.logistics.entity.waybill;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 面单渲染用的签收投影（读 work_pickup_dispatch_task 派件任务）。
 *
 * <p>该表没有独立的「司机姓名」列，只有 courierId（sys_user.id）；姓名在查询侧关联 sys_user.name。</p>
 */
@Data
public class WaybillSignView {

    /** 快递员ID（sys_user.id） */
    private Long courierId;

    /** 快递员姓名（sys_user.name，可能为空） */
    private String courierName;

    /** 手写签名图片URL */
    private String signSignature;

    /** 签收采集时间（移动端上报） */
    private LocalDateTime signTime;

    /** 任务确认时间（服务端写入，signTime 为空时回落用它） */
    private LocalDateTime confirmTime;
}
