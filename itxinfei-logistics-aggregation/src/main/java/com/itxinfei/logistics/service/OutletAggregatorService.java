package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.OutletSummaryVO;

import java.util.List;

/**
 * 网点库存汇总聚合（K1，《107》§SPEC-4.1，大屏用）。
 *
 * <p>聚合层只做编排：数据由 auth（网点数据属主）经 {@code /internal/outlet/summary} 算好，
 * 本层不复制网点查询逻辑。</p>
 */
public interface OutletAggregatorService {

    /**
     * 三级网点库存汇总树。
     *
     * @return data=List&lt;OutletSummaryVO&gt;；auth 不可用时返回空列表（BFF 侧按错误态提示）
     */
    List<OutletSummaryVO> summary();
}
