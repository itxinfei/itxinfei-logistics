package com.itxinfei.logistics.service.carrier;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.carrier.XfCarrierBid;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 承运商线路竞价报价服务（CAP-01 ④）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface IPdCarrierBidService extends IService<XfCarrierBid> {

    /**
     * 新增/修改报价（id 空=新增）：校验线路/承运商存在、报价>0、时效>0 且≤720 小时、
     * 生效日≤失效日、计价单位 1/2/3（空默认 1）；承运商必须满足严格准入（合作中 +
     * 道路运输许可证已登记且未过期）；启用状态下同线路+同承运商+同计价单位有效期不得重叠；
     * 修改时线路/承运商/计价单位均不允许变更。线路/承运商名称取库内快照。
     */
    XfCarrierBid saveBid(XfCarrierBid bid, Long operator);

    /**
     * 分页查询（线路、承运商、计价单位、状态筛选；已中标的排前面）
     */
    IPage<XfCarrierBid> page(Integer page, Integer pageSize, Long lineId, Long carrierId,
                             Integer priceUnit, Integer status);

    /**
     * 启用/停用（status 仅 0/1）；启用时校验承运商严格准入与有效期不重叠；
     * 停用已中标报价时同步清中标标记
     */
    boolean changeStatus(Long id, Integer status, Long operator);

    /**
     * 按线路 + 计价单位择优（只返回对象，不含 excluded 清单）：
     * 只统计启用、有效期内、承运商严格准入（合作中 + 许可证已登记且未过期）的报价；
     * maxHours 非空则候选只留时效≤maxHours（不影响 awarded 摘要，awarded 只取当前有效中标）；
     * 候选按 报价升序 → 时效升序 → 近一月准时率降序 排序，带 rank（1 为推荐）。
     *
     * @return {lineId, lineName, priceUnit, priceUnitName, awarded, candidates}
     */
    Map<String, Object> compare(Long lineId, Integer priceUnit, BigDecimal maxHours);

    /**
     * 中标：仅启用、有效期内、承运商严格准入合格的报价可中标；
     * 同线路同计价单位其它中标标记在事务内清除，保证唯一。
     */
    boolean award(Long id, Long operator);
}
