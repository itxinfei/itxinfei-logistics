package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.entity.CostExpense;
import com.itxinfei.logistics.entity.CostTimeSlotRate;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.mapper.CostTimeSlotRateMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ICostExpenseService;
import com.itxinfei.logistics.service.ITimeSlotChargeService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 取件时段费生成实现（卡 A-2 / C24）。
 *
 * <p>只在事务提交后由 {@code OrderServiceImpl.verifyPickupArrive} 调用；
 * 生成失败 fail-open——核销是主流程，不能因计费旁挂动作回滚或报错。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Slf4j
@Service
public class TimeSlotChargeServiceImpl implements ITimeSlotChargeService {

    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private CostTimeSlotRateMapper costTimeSlotRateMapper;

    @Autowired
    private ICostExpenseService costExpenseService;

    @Override
    public void chargeOnPickupVerify(Long orderId, Long verifierId) {
        try {
            if (orderId == null) {
                return;
            }
            Order order = orderMapper.selectById(orderId);
            if (order == null) {
                log.warn("[时段费] 订单不存在，跳过: orderId={}", orderId);
                return;
            }
            String slot = StringUtils.trimToNull(order.getPickupTimeSlot());
            if (slot == null) {
                // 未选时段：不收时段费（正常业务分支，不记 warn）
                return;
            }
            CostTimeSlotRate rate = costTimeSlotRateMapper.selectOne(new LambdaQueryWrapper<CostTimeSlotRate>()
                    .eq(CostTimeSlotRate::getSlotCode, slot)
                    .eq(CostTimeSlotRate::getEnabled, 1));
            if (rate == null) {
                log.warn("[时段费] 未配置时段[{}]费率，跳过（fail-open）: orderId={}", slot, orderId);
                return;
            }
            BigDecimal amount = rate.getRate();
            if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
                log.warn("[时段费] 时段[{}]费率非法({})，跳过: orderId={}", slot, amount, orderId);
                return;
            }
            LocalDateTime expenseTime = order.getPickupVerifyTime() != null
                    ? order.getPickupVerifyTime() : LocalDateTime.now();

            Map<String, Object> body = new HashMap<>();
            // bill_no = TS{订单id}：同一订单重复核销/重复触发只会命中幂等返回，不会重复计费
            body.put("billNo", "TS" + order.getId());
            body.put("costType", CostExpense.TYPE_TIME_SLOT);
            body.put("amount", amount.toPlainString());
            body.put("expenseTime", expenseTime.format(DATETIME_FMT));
            body.put("remark", "取件时段费（时段 " + slot + "）自动生成");

            costExpenseService.submit(body, verifierId);
            log.info("[时段费] 已生成待审记录: orderId={}, slot={}, amount={}, verifierId={}",
                    orderId, slot, amount, verifierId);
        } catch (Exception e) {
            log.error("[时段费] 生成失败（不阻断核销）: orderId={}, verifierId={}", orderId, verifierId, e);
        }
    }
}
