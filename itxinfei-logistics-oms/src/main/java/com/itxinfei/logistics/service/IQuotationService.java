package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.Quotation;

/**
 * 报价单服务（FEAT-003 报价单与协议价管理）
 */
public interface IQuotationService {

    /**
     * 新增/修改报价单（id 空=新增，status 重置为草稿；已转协议的单不可再改价格条款）。
     *
     * @return 落库后的报价单（含明细）；参数非法抛 IllegalArgumentException
     */
    Quotation saveQuotation(Quotation quotation, Long operator);

    /** 分页查询（memberId/status/keyword 过滤，按 id 倒序） */
    Page<Quotation> page(Integer page, Integer pageSize, String memberId, Integer status, String keyword);

    /** 详情（含明细行，按 sortNo 升序） */
    Quotation detail(Long id);

    /**
     * 转协议价：把报价单的价格条款写入 oms_price_agreement（生效），回写 agreementId 并置状态=2。
     * 仅草稿态可转；重复转换抛 IllegalStateException。
     *
     * @return 新建的协议ID
     */
    Long convertToAgreement(Long id, Long operator);

    /** 作废报价单（仅草稿态可作废）；返回 false=不存在或非草稿态 */
    boolean voidQuotation(Long id, Long operator);
}
