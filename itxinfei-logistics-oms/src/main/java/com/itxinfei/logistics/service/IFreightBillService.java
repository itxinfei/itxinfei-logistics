package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.entity.SettlementOrder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 客户运费账单 Service（P0-6b 应收对账闭环）
 *
 * <p>把已通的应收半环（签收→oms_settlement_order）拼成对账闭环：
 * generate 归集 → 对账视图 → confirm → write-off。详见《21》§1.5。</p>
 */
public interface IFreightBillService extends IService<FreightBill> {

    /**
     * 生成账单：归集该客户该账期内 应收(status∈{待对账,已对账}) 且未归账(bill_id 为空) 的结算单，
     * 落账单 + 回写结算单 bill_id。
     *
     * <p>幂等：同客户同账期已有未核销账单则拒绝（返回 null，由调用方提示单号），不重复归集。</p>
     *
     * @param customerId  客户id（settle_object_id）
     * @param periodStart 账期开始
     * @param periodEnd   账期结束
     * @param operatorId  操作人id（取自登录态）
     * @return 新建账单；若已存在未核销账单则返回 null
     */
    FreightBill generate(String customerId, LocalDate periodStart, LocalDate periodEnd, Long operatorId);

    /**
     * 生成账单（带对手方名称，FEAT-014）。
     *
     * <p>oms 无会员/客户查询能力，{@code counterparty} 由 web-manager 解析客户名后传入；
     * 为空时回落 {@code customerId}（页面显示为 id，不臆造名称）。</p>
     *
     * @param counterparty 对手方名称快照，可空
     */
    FreightBill generate(String customerId, LocalDate periodStart, LocalDate periodEnd, Long operatorId,
                         String counterparty);

    /**
     * 按账期批量出账（自动化月结）：扫描账期内所有「有可归集应收结算单」的客户，逐个复用
     * {@link #generate} 出账，口径与单次生成完全一致（幂等、锁定拒绝）。
     *
     * <p>用于 XXL-Job 定时月结：一次调用完成整月应收出账；已存在未核销账单或账期已锁定的客户计为
     * 「跳过」，单个客户异常不影响其余客户（部分成功语义，逐条留痕返回）。</p>
     *
     * @param periodStart 账期开始（yyyy-MM-dd）
     * @param periodEnd   账期结束（yyyy-MM-dd，含）
     * @param operatorId  操作人id；定时任务无登录态时传 null，按系统操作人（0）处理
     * @return 汇总：{periodStart, periodEnd, scanned, generated, skipped, failed,
     *         billNos[], failures[{customerId, reason}]}
     */
    Map<String, Object> generateByPeriod(String periodStart, String periodEnd, Long operatorId);

    /**
     * 对账视图：账单头 + 归集的结算单列表 + 差异标记（账单 total_amount vs Σ结算单 receivable_amount）。
     *
     * @param billId 账单id
     * @return { bill, settlements, sumReceivable, diff } ；账单不存在返回 null
     */
    Map<String, Object> reconcile(Long billId);

    /**
     * 确认账单：账单 0→1，联动其下结算单 0→1。
     *
     * @param billId      账单id
     * @param operatorId  操作人id
     * @return 是否成功（含状态合法性校验）
     */
    boolean confirm(Long billId, Long operatorId);

    /**
     * 核销账单：账单 1→2，联动其下结算单 1→2。
     *
     * @param billId      账单id
     * @param operatorId  操作人id
     * @return 是否成功（含状态合法性校验）
     */
    boolean writeOff(Long billId, Long operatorId);

    /**
     * 作废账单（3，终态；《79》卡 D ③）。
     *
     * <p>仅 0待确认 / 1已确认 可作废；作废后必须释放其下结算单
     * （bill_id 置空、状态回 0待对账），否则这些结算单将永远挂在作废账单下无法再归集。</p>
     *
     * @param billId     账单id
     * @param operatorId 操作人id（需财务主管权限，由 web-manager 权限码 finance:freight-bill:void 把关）
     * @param reason     作废原因（必填，落 void_reason 留痕）
     * @return 是否成功（含状态合法性、原因非空校验）
     */
    boolean voidBill(Long billId, Long operatorId, String reason);

    /**
     * 标记争议（4争议中；《79》卡 D ③）。
     *
     * <p>仅 0待确认 / 1已确认 可转入争议；争议期间账单不参与核销统计，
     * 结算单状态不变（仍挂在账单下，便于解除后继续流转）。</p>
     *
     * @param billId     账单id
     * @param operatorId 操作人id
     * @param reason     争议原因（必填，落 dispute_reason）
     * @return 是否成功
     */
    boolean dispute(Long billId, Long operatorId, String reason);

    /**
     * 解除争议：4争议中 → 1已确认（恢复到可核销状态，dispute_reason 清空）。
     *
     * @param billId     账单id
     * @param operatorId 操作人id
     * @return 是否成功
     */
    boolean resolveDispute(Long billId, Long operatorId);

    /**
     * 月结锁定（《139》D-71② A 钱路闭环）：把已确认账单置为「已关账」。
     *
     * <p>仅 {@code status=1已确认} 且 {@code lock_status=0} 可锁；CAS 条件更新
     * （id + lock_status=0），并发下影响 0 行即抛 {@code XfException(409,"账单状态已变更，请刷新重试")}。
     * 锁定<b>不产生任何资金动作</b>、不改历史金额，只是内部关账闸口：锁定后核销/作废/争议/
     * 解除争议/差异标记一律拒绝。</p>
     *
     * @param billId     账单id
     * @param operatorId 操作人id
     * @throws com.itxinfei.logistics.common.exception.XfException 不存在(404) / 未确认(400) / 并发冲突(409)
     */
    void lock(Long billId, Long operatorId);

    /**
     * 反锁（解除月结锁定）：{@code lock_status=1} → 0，并落最近一次反锁人/时间/原因。
     *
     * @param billId     账单id
     * @param reason     反锁原因（必填，最多 200 字）
     * @param operatorId 操作人id
     * @throws com.itxinfei.logistics.common.exception.XfException 原因空(400) / 未锁定(400) / 不存在(404) / 并发冲突(409)
     */
    void unlock(Long billId, String reason, Long operatorId);

    /**
     * 账期毛利口径对账（《79》卡 D ②，2026-12-15 用户拍板走"应收−应付−赔付"）。
     *
     * <p><b>口径与边界（务必照此理解，否则数字会被误读）</b>：
     * <ul>
     *   <li>receivable：本账单应收（客户维度，= 生成时 Σ结算单应收）；</li>
     *   <li>payable：账单账期内全部承运商应付合计（<b>全租户口径，不按客户拆分</b>——
     *       应付只挂承运商与运输任务，没有客户字段）；</li>
     *   <li>compensation：账期内"已赔付"理赔金额合计（同样为全租户口径）；</li>
     *   <li>grossProfit = receivable − payable − compensation，是<b>账期经营指标</b>，
     *       不是"客户账单与结算单之间的对账差异"（后者仍由 reconcile 的 diff 表达）；</li>
     *   <li>ratio = grossProfit / receivable；|ratio| 超阈值即 overThreshold=true。</li>
     * </ul>
     * </p>
     *
     * @param billId 账单id
     * @return 视图；账单不存在返回 null
     */
    Map<String, Object> diffDetail(Long billId);

    /**
     * 标记差异原因（枚举白名单 + 补充说明），用于毛利差额超阈值时的人工解释留痕。
     *
     * @param billId     账单id
     * @param reason     枚举名（{@link com.itxinfei.logistics.entity.FreightBillDiffReason}）
     * @param note       补充说明，可空，最多 200 字
     * @param operatorId 操作人id
     * @return 是否成功（账单不存在/枚举非法返回 false）
     */
    boolean markDiffReason(Long billId, String reason, String note, Long operatorId);

    /**
     * 查询账单关联的结算单列表。
     */
    List<SettlementOrder> listSettlements(Long billId);

    /**
     * 客户对账单列表（FEAT-014）：限本客户、排除已作废。
     *
     * <p>与 {@link #page} 的区别：{@code customerId} 必填（不允许不传查全部）、
     * 过滤掉已作废账单（作废对客户不可见）。归属校验由 BFF 完成，本方法只按传入的 customerId 收敛。</p>
     */
    com.baomidou.mybatisplus.core.metadata.IPage<FreightBill> statementPage(Integer page, Integer pageSize,
                                                                         String customerId, Integer status,
                                                                         String billType, String counterparty);

    /**
     * 对账单导出行（FEAT-014 验收②：可导出 + 差异行带原因标记）。
     *
     * <p>首行为账单头（账期/分项/总额/状态/差异/差异原因），其后每张归集结算单一明细行；
     * 列白名单固定并落 {@code oms_export_log} 留痕（谁、何时、什么条件、哪几列、多少行）。</p>
     *
     * @param billId     账单id
     * @param operatorId 操作人id（客户端=会员对应账号；管理端=登录用户）
     * @return 导出行（LinkedHashMap 保序）；账单不存在返回 null
     */
    List<Map<String, Object>> exportRows(Long billId, Long operatorId);

    /**
     * 账单分页列表（管理端列表页，2026-10-19 前端收口补齐）。
     *
     * @param page       页码（1 起）
     * @param pageSize   页大小
     * @param billNo     账单号（模糊，可空）
     * @param customerId 客户id（精确，可空）
     * @param status     状态（可空）
     * @param billType   账单类型（精确，可空；FEAT-014）
     * @param counterparty 对手方名称（模糊，可空；FEAT-014）
     * @return 分页结果，createTime 倒序
     */
    IPage<FreightBill> page(Integer page, Integer pageSize, String billNo, String customerId, Integer status,
                            String billType, String counterparty);

    /**
     * RPT-04 账期回款：按客户统计应收账龄四桶与回款率（《79》卡 E ②）。
     *
     * <p>口径：账龄基准日取账单 {@code period_end}（账期结束才开始计账龄），
     * 账龄天数 = endDate − periodEnd；四桶为 0-30 / 31-60 / 61-90 / 90+，只统计<b>未核销</b>金额；
     * 回款率 = 已核销金额 / 应收总额（状态 3 作废不计入应收）。</p>
     *
     * @param endDate 统计基准日（含当天）；为空取今天
     * @return { rows:[客户行], total:{四桶+回款率}, endDate, collected }
     */
    Map<String, Object> receivableAging(LocalDate endDate);

    /**
     * RPT-05 坏账账龄：超 90 天未核销挂"坏账风险"（《79》卡 E ③）。
     *
     * <p>风险判定：状态 ∈ {0 待对账, 1 已确认, 4 争议中} 且账龄（endDate − periodEnd）&gt; 90 天；
     * 坏账率 = 风险金额 / 总应收。处置动作沿用卡 D 的"标记争议"（{@link #dispute}）。</p>
     *
     * @param endDate 统计基准日（含当天）；为空取今天
     * @return { rows:[风险账单], riskAmount, totalReceivable, riskRate, endDate, collected }
     */
    Map<String, Object> badDebt(LocalDate endDate);
}
