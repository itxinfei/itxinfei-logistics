/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账服务接口（EMS-04）
 */
package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.EmsReconcileImportDTO;
import com.itxinfei.logistics.entity.EmsReconcileBill;

import java.util.Map;

/**
 * EMS 快递对账（EMS-04）：渠道月度账单导入 → 逐票与收件清单比对 → 差异处理 → 确认 → 结算。
 *
 * <p>金额口径以快递渠道账单为准，本系统只提供「这票是不是我们的、重量对不对、有没有漏票」的比对依据；
 * 系统侧不存渠道单价，因此不做金额重算，只把账单金额原样留痕供财务核。</p>
 */
public interface IEmsReconcileService {

    /** 导入账单并完成一次匹配（同渠道同账期已有非作废账单时拒绝） */
    EmsReconcileBill importBill(EmsReconcileImportDTO dto, Long operator);

    /** 账单分页 */
    Page<EmsReconcileBill> billPage(int page, int pageSize, String providerCode, String billMonth, Integer status);

    /** 账单详情：账单头 + 逐票明细 + 差异汇总 */
    Map<String, Object> billDetail(Long billId);

    /** 重新匹配（同一账单按当前收件清单重算差异，已作废账单不允许） */
    EmsReconcileBill reReconcile(Long billId, Long operator);

    /** 处理单条差异：handleStatus 1 已处理 / 2 已忽略 */
    boolean handleItem(Long itemId, Integer handleStatus, String remark, Long operator);

    /** 确认对账单（要求差异全部处理或忽略） */
    boolean confirmBill(Long billId, Long operator);

    /** 结算对账单（需先确认） */
    boolean settleBill(Long billId, Long operator);

    /** 作废对账单（已结算不可作废；作废后同渠道同账期可重新导入） */
    boolean voidBill(Long billId, String reason, Long operator);
}
