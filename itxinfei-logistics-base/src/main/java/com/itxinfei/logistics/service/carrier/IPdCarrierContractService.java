package com.itxinfei.logistics.service.carrier;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.carrier.XfCarrierContract;

import java.util.List;

/**
 * 承运商合同台账服务（CAP-01）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public interface IPdCarrierContractService extends IService<XfCarrierContract> {

    /**
     * 新增/修改合同（带 id 为改）。保存后回写承运商主表合同摘要。
     *
     * @param contract 合同
     * @param operator 操作人
     * @return 保存后的合同
     */
    XfCarrierContract saveContract(XfCarrierContract contract, Long operator);

    /**
     * 查询某承运商全部合同（履行中排前，按到期日升序）。
     *
     * @param carrierId 承运商 id
     * @return 合同列表
     */
    List<XfCarrierContract> listByCarrier(Long carrierId);

    /**
     * 终止合同（不可逆），只允许履行中的合同；终止后回写承运商主表合同摘要。
     *
     * @param id       合同 id
     * @param reason   终止原因（必填）
     * @param operator 操作人
     * @return 是否成功
     */
    boolean terminate(Long id, String reason, Long operator);

    /**
     * 把承运商当前有效合同摘要回写到 {@code base_carrier.contract_no / contract_expiry}。
     *
     * @param carrierId 承运商 id
     */
    void syncCarrierContractSummary(Long carrierId);
}
