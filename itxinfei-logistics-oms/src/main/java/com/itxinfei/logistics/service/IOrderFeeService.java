package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.OrderFee;
import com.itxinfei.logistics.service.dto.RateCardPriceResult;
import java.math.BigDecimal;
import java.util.List;

/**
 * 订单附加费明细服务（POD-03 第一期）
 */
public interface IOrderFeeService extends IService<OrderFee> {

    /** 按订单查明细（create_time 升序） */
    List<OrderFee> listByOrderId(String orderId);

    /** 订单附加费合计 */
    BigDecimal sumByOrderId(String orderId);

    /**
     * 人工补录附加费（feeCode 须存在于费用项配置；来源强制=人工）
     *
     * @return 落库明细；参数非法抛 IllegalArgumentException
     */
    OrderFee addManual(OrderFee fee, Long operatorId, String operatorName);

    /**
     * 按费用项配置自动生成订单附加费明细：
     * 固定金额项=原额；按运费比例项=订单运费×ratio。同 fee_code 已有明细幂等跳过。
     *
     * @return 本次新生成的明细列表（可能为空=无可生成项或全部已存在）
     */
    List<OrderFee> calculateForOrder(Long orderId, Long operatorId, String operatorName);

    /**
     * 按计费结果写入自动附加费分项（FEAT-004 费率卡）：金额/名称/计算依据来自费率卡命中结果，
     * 来源强制=自动（source=1）；同 fee_code 已有明细幂等跳过。
     *
     * @param fees 费率卡算出的附加费分项（feeCode/feeName/amount/calcBasis）
     * @return 本次新落库的明细列表（可能为空=全部已存在或无有效项）
     */
    List<OrderFee> addAutoFees(Long orderId, List<RateCardPriceResult.FeeAmount> fees,
                               Long operatorId, String operatorName);

    /**
     * FEAT-024：超区费自动落库。金额取 oms_fee_item 中启用的 OUT_AREA 配置
     * （固定金额原额 / 按运费比例=运费×ratio），来源强制=自动，同订单已有 OUT_AREA 幂等跳过。
     *
     * @param freightAmount 订单基础运费（比例计费基数）
     * @return 落库明细；费用项未配置/停用/金额非法时返回 null（只记日志，不影响下单）
     */
    OrderFee writeOutAreaFee(Long orderId, BigDecimal freightAmount, Long operatorId, String operatorName);

    /**
     * FEAT-024 人工复核入口：撤销某订单指定费用项的「自动」明细（仅 source=自动，人工补录不可撤）。
     *
     * @return 撤销条数
     */
    int cancelAutoFee(String orderId, String feeCode, Long operatorId, String operatorName);

    /**
     * C20 二期 PRORATE：部分签收「少收」核减——按 实收/计划 比例落一条负向附加费（feeCode=PARTIAL_REDUCTION）。
     *
     * <p>金额只读纪律下不改 {@code settle} 全额，靠负 fee 使账单净额 = 全额 × 实收/计划。
     * 同订单已核减则幂等跳过（补偿重投/双触发安全）。非少收（无基准、实收≥计划、实收≤0）一律不核减。</p>
     *
     * @param planQty 计划件数（>0）
     * @param recvQty 实收件数（0 &lt; recvQty &lt; planQty 才核减）
     * @return 落库负 fee；不满足核减条件返回 null
     */
    OrderFee applyPartialReduction(Long orderId, int planQty, int recvQty, Long operatorId, String operatorName);
}
