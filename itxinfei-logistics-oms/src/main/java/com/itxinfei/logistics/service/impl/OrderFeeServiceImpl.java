package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.FeeItem;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OrderFee;
import com.itxinfei.logistics.mapper.OrderFeeMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.IFeeItemService;
import com.itxinfei.logistics.service.IOrderFeeService;
import com.itxinfei.logistics.service.dto.RateCardPriceResult;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 订单附加费明细服务实现（POD-03 第一期）
 *
 * <p>第一期明细独立存表不改写 order.amount（不破坏现有 Drools 主流程与既有对账）。</p>
 */
@Slf4j
@Service
public class OrderFeeServiceImpl extends ServiceImpl<OrderFeeMapper, OrderFee> implements IOrderFeeService {

    @Autowired
    private OrderMapper orderMapper;

    /** @Lazy 断环：OrderFeeServiceImpl → IFeeItemService */
    @Lazy
    @Autowired
    private IFeeItemService feeItemService;

    @Override
    public List<OrderFee> listByOrderId(String orderId) {
        if (StringUtils.isBlank(orderId)) {
            return new ArrayList<>();
        }
        return this.list(new LambdaQueryWrapper<OrderFee>()
                .eq(OrderFee::getOrderId, orderId)
                .orderByAsc(OrderFee::getCreateTime));
    }

    @Override
    public BigDecimal sumByOrderId(String orderId) {
        BigDecimal sum = BigDecimal.ZERO;
        for (OrderFee fee : listByOrderId(orderId)) {
            if (fee.getAmount() != null) {
                sum = sum.add(fee.getAmount());
            }
        }
        return sum;
    }

    @Override
    public OrderFee addManual(OrderFee fee, Long operatorId, String operatorName) {
        if (StringUtils.isBlank(fee.getOrderId())) {
            throw new IllegalArgumentException("订单id不能为空");
        }
        if (StringUtils.isBlank(fee.getFeeCode())) {
            throw new IllegalArgumentException("费用项编码不能为空");
        }
        if (fee.getAmount() == null || fee.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("金额必须大于 0");
        }
        FeeItem item = feeItemService.getOne(
                new LambdaQueryWrapper<FeeItem>().eq(FeeItem::getFeeCode, fee.getFeeCode()).last("LIMIT 1"));
        if (item == null) {
            throw new IllegalArgumentException("费用项不存在：" + fee.getFeeCode());
        }
        LocalDateTime now = LocalDateTime.now();
        fee.setFeeName(item.getFeeName());
        fee.setSource(OrderFee.SOURCE_MANUAL);
        fee.setOperatorId(operatorId);
        fee.setOperatorName(operatorName);
        fee.setCreateBy(operatorId);
        fee.setCreateTime(now);
        fee.setUpdateBy(operatorId);
        fee.setUpdateTime(now);
        this.save(fee);
        log.info("[附加费] 人工补录 orderId={} feeCode={} amount={} 操作人={}",
                fee.getOrderId(), fee.getFeeCode(), fee.getAmount(), operatorName);
        return fee;
    }

    @Override
    public List<OrderFee> calculateForOrder(Long orderId, Long operatorId, String operatorName) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在：" + orderId);
        }
        if (order.getAmount() == null || order.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("订单无有效运费金额，无法按比例生成附加费");
        }
        List<FeeItem> items = feeItemService.list(new LambdaQueryWrapper<FeeItem>()
                .eq(FeeItem::getStatus, FeeItem.STATUS_ENABLED));
        List<OrderFee> existing = listByOrderId(String.valueOf(orderId));
        List<OrderFee> created = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (FeeItem item : items) {
            if (existing.stream().anyMatch(f -> item.getFeeCode().equals(f.getFeeCode()))) {
                continue;
            }
            OrderFee fee = new OrderFee();
            fee.setOrderId(String.valueOf(orderId));
            fee.setFeeCode(item.getFeeCode());
            fee.setFeeName(item.getFeeName());
            fee.setSource(OrderFee.SOURCE_AUTO);
            fee.setOperatorId(operatorId);
            fee.setOperatorName(operatorName);
            if (item.getCalcType() != null && item.getCalcType() == FeeItem.CALC_TYPE_RATIO
                    && item.getRatio() != null) {
                BigDecimal amount = order.getAmount().multiply(item.getRatio()).setScale(2, RoundingMode.HALF_UP);
                fee.setAmount(amount);
                fee.setCalcBasis("运费 " + order.getAmount() + " × " + item.getRatio().stripTrailingZeros().toPlainString()
                        + " = " + amount);
            } else if (item.getCalcType() != null && item.getCalcType() == FeeItem.CALC_TYPE_FIXED
                    && item.getFixedAmount() != null) {
                fee.setAmount(item.getFixedAmount());
                fee.setCalcBasis("固定金额 " + item.getFixedAmount() + " 元");
            } else {
                continue;
            }
            // 金额为 0/负数的费用项不生成明细（如尚未配置金额的 OUT_AREA），避免 0 元行污染账单
            if (fee.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                log.warn("[附加费] 费用项金额为 0，跳过 orderId={} feeCode={}", orderId, item.getFeeCode());
                continue;
            }
            fee.setCreateBy(operatorId);
            fee.setCreateTime(now);
            fee.setUpdateBy(operatorId);
            fee.setUpdateTime(now);
            this.save(fee);
            created.add(fee);
        }
        log.info("[附加费] 自动生成 orderId={} 运费={} 生成 {} 项（启用 {} 项）",
                orderId, order.getAmount(), created.size(), items.size());
        return created;
    }

    @Override
    public List<OrderFee> addAutoFees(Long orderId, List<RateCardPriceResult.FeeAmount> fees,
                                      Long operatorId, String operatorName) {
        if (orderId == null) {
            throw new IllegalArgumentException("订单id不能为空");
        }
        if (fees == null || fees.isEmpty()) {
            return new ArrayList<>();
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在：" + orderId);
        }
        List<OrderFee> existing = listByOrderId(String.valueOf(orderId));
        List<OrderFee> created = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (RateCardPriceResult.FeeAmount fee : fees) {
            if (fee == null || StringUtils.isBlank(fee.getFeeCode())) {
                continue;
            }
            if (fee.getAmount() == null || fee.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                log.warn("[附加费] 费率卡分项金额非法，跳过 orderId={} feeCode={}", orderId, fee.getFeeCode());
                continue;
            }
            if (existing.stream().anyMatch(f -> fee.getFeeCode().equals(f.getFeeCode()))
                    || created.stream().anyMatch(f -> fee.getFeeCode().equals(f.getFeeCode()))) {
                continue;
            }
            FeeItem item = feeItemService.getOne(new LambdaQueryWrapper<FeeItem>()
                    .eq(FeeItem::getFeeCode, fee.getFeeCode())
                    .eq(FeeItem::getStatus, FeeItem.STATUS_ENABLED)
                    .last("LIMIT 1"));
            if (item == null) {
                log.warn("[附加费] 费率卡分项费用项未启用，跳过 orderId={} feeCode={}", orderId, fee.getFeeCode());
                continue;
            }
            OrderFee entity = new OrderFee();
            entity.setOrderId(String.valueOf(orderId));
            entity.setFeeCode(item.getFeeCode());
            // 名称以费用项配置为准；计费结果携带的名称仅作配置缺失时的兜底快照
            entity.setFeeName(StringUtils.isNotBlank(item.getFeeName()) ? item.getFeeName() : fee.getFeeName());
            entity.setAmount(fee.getAmount());
            entity.setSource(OrderFee.SOURCE_AUTO);
            entity.setCalcBasis(fee.getCalcBasis());
            entity.setOperatorId(operatorId);
            entity.setOperatorName(operatorName);
            entity.setCreateBy(operatorId);
            entity.setCreateTime(now);
            entity.setUpdateBy(operatorId);
            entity.setUpdateTime(now);
            this.save(entity);
            created.add(entity);
        }
        if (!created.isEmpty()) {
            log.info("[附加费] 费率卡自动写入 orderId={} 生成 {} 项", orderId, created.size());
        }
        return created;
    }

    @Override
    public OrderFee writeOutAreaFee(Long orderId, BigDecimal freightAmount, Long operatorId, String operatorName) {
        if (orderId == null) {
            throw new IllegalArgumentException("订单id不能为空");
        }
        // 幂等：已存在 OUT_AREA 明细（自动或人工）不再重复写
        boolean exists = this.count(new LambdaQueryWrapper<OrderFee>()
                .eq(OrderFee::getOrderId, String.valueOf(orderId))
                .eq(OrderFee::getFeeCode, FeeItem.CODE_OUT_AREA)) > 0;
        if (exists) {
            log.info("[附加费] 超区费已存在，跳过 orderId={}", orderId);
            return null;
        }
        FeeItem item = feeItemService.getOne(new LambdaQueryWrapper<FeeItem>()
                .eq(FeeItem::getFeeCode, FeeItem.CODE_OUT_AREA)
                .eq(FeeItem::getStatus, FeeItem.STATUS_ENABLED)
                .last("LIMIT 1"));
        if (item == null) {
            log.warn("[附加费] 超区费费用项未配置或未启用，跳过 orderId={}", orderId);
            return null;
        }
        BigDecimal amount;
        String basis;
        if (item.getCalcType() != null && item.getCalcType() == FeeItem.CALC_TYPE_RATIO
                && item.getRatio() != null) {
            if (freightAmount == null || freightAmount.compareTo(BigDecimal.ZERO) <= 0) {
                log.warn("[附加费] 超区费按比例计费但订单无有效运费，跳过 orderId={}", orderId);
                return null;
            }
            amount = freightAmount.multiply(item.getRatio()).setScale(2, RoundingMode.HALF_UP);
            basis = "运费 " + freightAmount + " × " + item.getRatio().stripTrailingZeros().toPlainString()
                    + " = " + amount;
        } else if (item.getCalcType() != null && item.getCalcType() == FeeItem.CALC_TYPE_FIXED
                && item.getFixedAmount() != null) {
            amount = item.getFixedAmount();
            basis = "固定金额 " + amount + " 元";
        } else {
            log.warn("[附加费] 超区费费用项配置不完整，跳过 orderId={}", orderId);
            return null;
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            log.warn("[附加费] 超区费金额为 0，不落明细 orderId={}（费用项默认 0 元需财务先配置）", orderId);
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        OrderFee entity = new OrderFee();
        entity.setOrderId(String.valueOf(orderId));
        entity.setFeeCode(item.getFeeCode());
        entity.setFeeName(item.getFeeName());
        entity.setAmount(amount);
        entity.setSource(OrderFee.SOURCE_AUTO);
        entity.setCalcBasis(basis);
        entity.setOperatorId(operatorId);
        entity.setOperatorName(operatorName);
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        entity.setUpdateBy(operatorId);
        entity.setUpdateTime(now);
        this.save(entity);
        log.info("[附加费] 超区费自动写入 orderId={} amount={} 操作人={}", orderId, amount, operatorName);
        return entity;
    }

    /** C20 部分签收核减费用项编码（对齐 oms_fee_item.PARTIAL_REDUCTION）。 */
    private static final String FEE_CODE_PARTIAL_REDUCTION = "PARTIAL_REDUCTION";

    @Override
    public OrderFee applyPartialReduction(Long orderId, int planQty, int recvQty, Long operatorId, String operatorName) {
        // 仅"少收"才核减：无计划基准 / 实收≤0 / 实收≥计划 一律不核减（安全侧，绝不多扣）
        if (orderId == null || planQty <= 0 || recvQty <= 0 || recvQty >= planQty) {
            return null;
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null || order.getAmount() == null || order.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            log.warn("[部分核减] 订单不存在或无有效运费，跳过 orderId={}", orderId);
            return null;
        }
        // 幂等：同订单已核减过不重复（补偿重投 / 双路径触发安全）
        boolean exists = this.count(new LambdaQueryWrapper<OrderFee>()
                .eq(OrderFee::getOrderId, String.valueOf(orderId))
                .eq(OrderFee::getFeeCode, FEE_CODE_PARTIAL_REDUCTION)) > 0;
        if (exists) {
            log.info("[部分核减] 订单[{}]已核减，幂等跳过", orderId);
            return null;
        }
        // 核减额 = 全额 × (1 - 实收/计划)，2 位四舍五入
        BigDecimal ratio = BigDecimal.valueOf(recvQty)
                .divide(BigDecimal.valueOf(planQty), 6, RoundingMode.HALF_UP);
        BigDecimal deduction = order.getAmount().multiply(BigDecimal.ONE.subtract(ratio))
                .setScale(2, RoundingMode.HALF_UP);
        if (deduction.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        OrderFee entity = new OrderFee();
        entity.setOrderId(String.valueOf(orderId));
        entity.setFeeCode(FEE_CODE_PARTIAL_REDUCTION);
        entity.setFeeName("部分签收核减");
        entity.setAmount(deduction.negate()); // 负额：核减应收
        entity.setSource(OrderFee.SOURCE_AUTO);
        entity.setCalcBasis(String.format("部分签收 实收%d/计划%d：核减 -%s",
                recvQty, planQty, deduction.toPlainString()));
        entity.setOperatorId(operatorId);
        entity.setOperatorName(operatorName);
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        entity.setUpdateBy(operatorId);
        entity.setUpdateTime(now);
        this.save(entity);
        log.info("[部分核减] 落负 fee orderId={} 实收{}/计划{} 核减-{}", orderId, recvQty, planQty, deduction);
        return entity;
    }

    @Override
    public int cancelAutoFee(String orderId, String feeCode, Long operatorId, String operatorName) {
        if (StringUtils.isBlank(orderId) || StringUtils.isBlank(feeCode)) {
            throw new IllegalArgumentException("订单id与费用项编码不能为空");
        }
        // 复核入口只开放超区费：费率卡自动分项有计价依据，误判需走商务流程而非页面删除
        if (!FeeItem.CODE_OUT_AREA.equals(feeCode)) {
            throw new IllegalArgumentException("仅支持撤销超区费（OUT_AREA）");
        }
        List<OrderFee> autos = this.list(new LambdaQueryWrapper<OrderFee>()
                .eq(OrderFee::getOrderId, orderId)
                .eq(OrderFee::getFeeCode, feeCode)
                .eq(OrderFee::getSource, OrderFee.SOURCE_AUTO));
        if (autos.isEmpty()) {
            return 0;
        }
        this.removeByIds(autos.stream().map(OrderFee::getId).collect(java.util.stream.Collectors.toList()));
        log.info("[附加费] 撤销自动明细 orderId={} feeCode={} 共 {} 条 操作人={}",
                orderId, feeCode, autos.size(), operatorName);
        return autos.size();
    }
}
