package com.itxinfei.logistics.service.waybill;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;

/**
 * 电子面单服务（A-5 /《104-电子面单MVP规格》）。
 *
 * <p>面单是签收的<b>旁挂产物</b>：不参与订单/运单状态机，任何生成失败都不允许影响签收结果。</p>
 */
public interface IWaybillService {

    /**
     * 签收后生成面单（一条订单一条记录，重复签收返回既有记录，幂等）。
     *
     * @param orderId           oms_order.id
     * @param transportOrderNo  运输单号（可空）
     * @param dispatchTaskId    派件任务ID（work_pickup_dispatch_task.id，用于取签名/签收时间，可空）
     * @param operatorId        触发操作人（可空，仅留痕）
     */
    WaybillRecord generateOnDispatch(Long orderId, String transportOrderNo, Long dispatchTaskId, Long operatorId);

    /**
     * 同上，额外指定承运商编码（111 §SPEC-2：按承运商路由渠道取号）。
     *
     * <p>默认实现忽略 carrierCode 直接走本地渲染口径，保证既有调用方与实现不受影响。</p>
     *
     * @param carrierCode 承运商编码（可空；空=走 {@code xinfei.courier.default-code}）
     */
    default WaybillRecord generateOnDispatch(Long orderId, String transportOrderNo, Long dispatchTaskId,
                                             Long operatorId, String carrierCode) {
        return generateOnDispatch(orderId, transportOrderNo, dispatchTaskId, operatorId);
    }

    /**
     * 打印面单：status → PRINTED(1)、print_count+1、last_print_at/last_print_by 更新。
     * pdf_url 为空时顺带补生成，保证「打印即可拿 PDF」。
     */
    WaybillRecord print(Long recordId, Long operatorId);

    /** 按主键查（带租户条件） */
    WaybillRecord getById(Long id);

    /** 按订单号查最近一条面单 */
    WaybillRecord getLatestByOrderNo(String orderNo);

    /** 按订单 ID 查最近一条面单（司机端/客户端越权校验用：record.courierId 必须等于当前派送员） */
    WaybillRecord getLatestByOrderId(Long orderId);

    /** 管理端分页列表 */
    IPage<WaybillRecord> page(int page, int pageSize, String orderNo, Integer status);

    /** 下载 PDF 字节（pdf_url 为空先补生成） */
    byte[] loadPdf(Long recordId);
}
