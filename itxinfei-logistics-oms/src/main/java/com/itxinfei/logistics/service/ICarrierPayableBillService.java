package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.CarrierPayableBill;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 承运商对账单服务（FEAT-015）
 *
 * <p>职责边界：对账单「生成归集 / 确认 / 差异调整」，不碰付款（付款在 {@link IPayablePaymentService}）。
 * 账单是付款的凭据，一旦生成即快照：总额只在差异增删时重算，不随后续明细状态漂移。</p>
 */
public interface ICarrierPayableBillService extends IService<CarrierPayableBill> {

    /**
     * 生成对账单（幂等：同承运商同账期只落一张）。
     *
     * <p>归集范围：该承运商该账期内 {@code status=已确认} 且 {@code bill_id IS NULL} 的应付行；
     * 生成后把这些行的 bill_id 回写为本单，后续再生成不再纳入。
     * 账期归属按应付行 create_time（运输任务交付月＝成本发生月），与 monthly-summary 口径一致。</p>
     *
     * @param carrierId 承运商 id（必填）
     * @param periodMonth 账期 yyyy-MM，空则取当前月
     * @return 新建或既有的账单；无可归集行返回 null
     */
    CarrierPayableBill generate(Long carrierId, String periodMonth, Long operatorId);

    /**
     * 按账期批量出账（自动化月结）：扫描该账期内所有「有已确认未归集应付行」的承运商，
     * 逐个复用 {@link #generate}，口径与单次生成完全一致（幂等、锁定拒绝）。
     *
     * <p>用于 XXL-Job 定时月结；已存在账单或账期已锁定的承运商计为「跳过」，
     * 单个异常不影响其余承运商（部分成功语义，逐条留痕返回）。</p>
     *
     * @param periodStart 账期开始（yyyy-MM-dd），须与 periodEnd 同月
     * @param periodEnd   账期结束（yyyy-MM-dd，含）
     * @param operatorId  操作人id；定时任务无登录态时传 null，按系统操作人（0）处理
     * @return 汇总：{periodMonth, scanned, generated, skipped, failed, billNos[], failures[{carrierId, reason}]}
     */
    Map<String, Object> generateByPeriod(String periodStart, String periodEnd, Long operatorId);

    /** 分页查询 */
    IPage<CarrierPayableBill> page(Integer page, Integer pageSize, String billNo, Long carrierId, Integer status);

    /**
     * 账单详情：{ bill, items(归集的应付行), diffs(差异行) }；不存在返回 null。
     */
    Map<String, Object> detail(Long id);

    /** 确认对账单（0→1）：确认后才允许申请付款 */
    boolean confirm(Long id, Long operatorId, String remark);

    /**
     * 追加差异行并重算账单总额（仅待确认态可改）。
     *
     * @param amount   差异金额，可正可负，不可为 0
     * @param reason   见 CarrierPayableBillDiff.REASON_*
     */
    boolean addDiff(Long billId, Long payableId, BigDecimal amount, String reason, String remark, Long operatorId);

    /** 删除差异行并重算账单总额（仅待确认态可改） */
    boolean removeDiff(Long diffId, Long operatorId);

    /**
     * 月结锁定（《139》D-71② A 钱路闭环）：把已确认对账单置为「已关账」。
     *
     * <p>仅 {@code status=1已确认} 且 {@code lock_status=0} 可锁；CAS 条件更新
     * （id + lock_status=0），并发下影响 0 行即抛 {@code XfException(409,"账单状态已变更，请刷新重试")}。
     * 锁定后差异行增删与付款申请一律拒绝；不产生资金动作、不改历史金额。</p>
     *
     * @throws com.itxinfei.logistics.common.exception.XfException 不存在(404) / 未确认(400) / 并发冲突(409)
     */
    void lock(Long id, Long operatorId);

    /**
     * 反锁（解除月结锁定）：{@code lock_status=1} → 0，落最近一次反锁人/时间/原因（原因必填）。
     *
     * @throws com.itxinfei.logistics.common.exception.XfException 原因空(400) / 未锁定(400) / 不存在(404) / 并发冲突(409)
     */
    void unlock(Long id, String reason, Long operatorId);
}
