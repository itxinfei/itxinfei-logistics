package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.TransportSplitMergeLogDTO;
import com.itxinfei.logistics.DTO.WaybillSplitDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.entity.TransportOrder;

import java.util.List;

/**
 * 运单拆合单服务（ORD-05）
 */
public interface IWaybillSplitMergeService {

    /**
     * 合单：将多个待调度运单归入一个主单
     *
     * <p>D-50 同线路合单三要素（线路/时效/目的网点）因订单表字段不全降级为
     * 「同当前网点 + 同收件区县」校验（维度受 {@code waybill.merge.check.dimensions} 控制，
     * 待 D-50 字段落地后升级）。</p>
     *
     * @param mainId       主运单ID
     * @param childIds     子运单ID集合（不含主单）
     * @param operatorName 操作人
     * @throws IllegalArgumentException 校验不通过
     */
    void merge(Long mainId, List<Long> childIds, String operatorName);

    /**
     * 拆单：解除合并组，组内全部运单还原 normal
     *
     * @param mainId       主运单ID
     * @param operatorName 操作人
     * @throws IllegalArgumentException 校验不通过
     */
    void split(Long mainId, String operatorName);

    /**
     * 订单拆件（一单多运单）：一张待调度运单拆成 N 张子运单
     *
     * <p>规则（《82》§PRD-3.3 / §PRD-6.1）：
     * ① 仅待调度且 merge_status=normal 的父运单可拆（allow.status 配置可放宽调度状态）；
     * ② 子单数 2 ~ {@code waybill.split.max.children}；
     * ③ 原因按 {@code waybill.split.reason.required} 决定是否必填；
     * ④ 子单件数/重量合计与订单申报值（oms_order_cargo 汇总）比对，
     *    {@code waybill.split.quantity.check}=strict 不等则拒绝、=warn 仅告警放行；
     * ⑤ 每张子单写留痕（op_type=2），父单 aggregate_status 初始化为 1（进行中）。</p>
     *
     * @param id           父运单ID
     * @param splitDTO     子单明细 + 原因
     * @param operatorName 操作人
     * @return 新建的子运单列表
     * @throws IllegalArgumentException 校验不通过（由调用方转 400，不落库）
     */
    List<TransportOrder> splitOrder(Long id, WaybillSplitDTO splitDTO, String operatorName);

    /**
     * 拆合留痕分页（时间倒序）
     *
     * @param page     页码（1 起）
     * @param pageSize 页尺寸
     * @return 留痕分页
     */
    PageResponse<TransportSplitMergeLogDTO> pageLog(Integer page, Integer pageSize);
}
