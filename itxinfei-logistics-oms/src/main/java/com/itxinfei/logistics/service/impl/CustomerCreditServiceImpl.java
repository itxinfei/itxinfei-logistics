package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CustomerCredit;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.CustomerCreditMapper;
import com.itxinfei.logistics.service.ICustomerCreditService;
import com.itxinfei.logistics.service.ISettlementOrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 客户价值快照实现（《79》卡 E ⑤ RPT-07）。
 *
 * <p>数据来源只有 oms_settlement_order 一张表：客户、应收方向、receivable_amount。
 * 不用账单表，是因为账单是账期聚合结果，会把"单均金额"这个指标抹平。</p>
 */
@Slf4j
@Service
public class CustomerCreditServiceImpl extends ServiceImpl<CustomerCreditMapper, CustomerCredit>
        implements ICustomerCreditService {

    /** 结算维度：1 客户（真源 oms_settlement_order.settle_object_type） */
    private static final int OBJECT_TYPE_CUSTOMER = 1;
    /** 方向：1 应收 */
    private static final int DIRECTION_RECEIVABLE = 1;

    @Autowired
    private ISettlementOrderService settlementOrderService;

    /**
     * 等级阈值（外部化）：默认 5 档，单位元。
     * 改成别的档位只需改配置，不动代码——卡 E 明确"无硬编码阈值"。
     */
    @Value("${report.customer-credit.thresholds:0,10000,50000,200000,1000000}")
    private String thresholdsConfig;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuild(LocalDate startDate, LocalDate endDate, Long operatorId) {
        LocalDate from = startDate;
        LocalDate to = endDate == null ? LocalDate.now() : endDate;
        if (from != null && to.isBefore(from)) {
            throw new IllegalArgumentException("统计区间不合法（结束早于开始）");
        }

        // 区间过滤：period_start / period_end 允许为空（历史结算单有大量空账期），
        // 空值表示"账期未界定"，按不限区间处理，不能用 <= 直接比 —— MySQL 里 NULL <= x 恒为 false，
        // 会把这类单据整批漏掉，导致归集金额小于实际应收。
        List<SettlementOrder> orders = settlementOrderService.list(new LambdaQueryWrapper<SettlementOrder>()
                .eq(SettlementOrder::getSettleObjectType, OBJECT_TYPE_CUSTOMER)
                .eq(SettlementOrder::getDirection, DIRECTION_RECEIVABLE)
                .and(from != null, w -> w.isNull(SettlementOrder::getPeriodStart)
                        .or().ge(SettlementOrder::getPeriodStart, from))
                .and(w -> w.isNull(SettlementOrder::getPeriodEnd)
                        .or().le(SettlementOrder::getPeriodEnd, to))
                .isNotNull(SettlementOrder::getSettleObjectId));

        Map<String, List<SettlementOrder>> byClient = new LinkedHashMap<>();
        for (SettlementOrder order : orders) {
            if (StringUtils.isBlank(order.getSettleObjectId())) {
                continue;
            }
            byClient.computeIfAbsent(order.getSettleObjectId(), k -> new ArrayList<>()).add(order);
        }

        BigDecimal[] levels = thresholds();
        LocalDateTime now = LocalDateTime.now();
        // 分档统计：给页面画等级分布用
        Map<Integer, int[]> levelStats = new TreeMap<>();
        BigDecimal[] levelAmount = new BigDecimal[levels.length];
        for (int i = 0; i < levelAmount.length; i++) {
            levelAmount[i] = BigDecimal.ZERO;
        }

        int clientCount = 0;
        for (Map.Entry<String, List<SettlementOrder>> entry : byClient.entrySet()) {
            BigDecimal total = BigDecimal.ZERO;
            for (SettlementOrder order : entry.getValue()) {
                total = total.add(order.getReceivableAmount() == null ? BigDecimal.ZERO : order.getReceivableAmount());
            }
            int count = entry.getValue().size();
            BigDecimal avg = count == 0 ? BigDecimal.ZERO
                    : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
            int level = levelOf(total, levels);

            // 覆盖式写入：一个客户只保留最新一次归集结果（表上有 uk_tenant_client）
            CustomerCredit existing = lambdaQuery()
                    .eq(CustomerCredit::getClientId, entry.getKey())
                    .one();
            CustomerCredit credit = existing == null ? new CustomerCredit() : existing;
            credit.setClientId(entry.getKey());
            credit.setLevel(level);
            credit.setTotalAmount(total);
            credit.setOrderCount(count);
            credit.setAvgAmount(avg);
            credit.setStatStart(from);
            credit.setStatEnd(to);
            credit.setComputeTime(now);
            credit.setUpdateBy(operatorId);
            credit.setUpdateTime(now);
            if (existing == null) {
                credit.setCreateBy(operatorId);
                credit.setCreateTime(now);
                try {
                    save(credit);
                } catch (DuplicateKeyException e) {
                    // 并发归集撞 uk_tenant_client：另一事务已落行，转更新既有行，不整批重建失败
                    log.info("[客户价值] 并发归集撞唯一键，转更新: clientId={}", entry.getKey());
                    CustomerCredit concurrent = lambdaQuery()
                            .eq(CustomerCredit::getClientId, entry.getKey()).one();
                    if (concurrent != null) {
                        credit.setId(concurrent.getId());
                        updateById(credit);
                    }
                }
            } else {
                updateById(credit);
            }

            levelStats.computeIfAbsent(level, k -> new int[1])[0]++;
            levelAmount[level - 1] = levelAmount[level - 1].add(total);
            clientCount++;
        }

        List<Map<String, Object>> levelRows = new ArrayList<>();
        for (int i = 0; i < levels.length; i++) {
            int level = i + 1;
            Map<String, Object> row = new HashMap<>();
            row.put("level", level);
            row.put("threshold", levels[i]);
            row.put("clientCount", levelStats.getOrDefault(level, new int[]{0})[0]);
            row.put("totalAmount", levelAmount[i]);
            levelRows.add(row);
        }

        log.info("[客户价值] 归集完成: 客户数={}, 区间={}~{}", clientCount, from, to);
        Map<String, Object> vo = new HashMap<>();
        vo.put("clientCount", clientCount);
        vo.put("startDate", from == null ? null : from.toString());
        vo.put("endDate", to.toString());
        vo.put("levels", levelRows);
        vo.put("thresholds", levels);
        return vo;
    }

    @Override
    public IPage<CustomerCredit> page(Integer page, Integer pageSize, Integer level) {
        return lambdaQuery()
                .eq(level != null, CustomerCredit::getLevel, level)
                .orderByDesc(CustomerCredit::getTotalAmount)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public Map<String, Object> trend(String clientId, Integer months) {
        if (StringUtils.isBlank(clientId)) {
            throw new IllegalArgumentException("客户id不能为空");
        }
        int span = months == null || months < 1 ? 6 : Math.min(months, 24);
        YearMonth fromMonth = YearMonth.now().minusMonths(span - 1L);
        LocalDate from = fromMonth.atDay(1);

        List<SettlementOrder> orders = settlementOrderService.list(new LambdaQueryWrapper<SettlementOrder>()
                .eq(SettlementOrder::getSettleObjectType, OBJECT_TYPE_CUSTOMER)
                .eq(SettlementOrder::getDirection, DIRECTION_RECEIVABLE)
                .eq(SettlementOrder::getSettleObjectId, clientId)
                .ge(SettlementOrder::getPeriodStart, from));

        // 按 period_start 的年月归组；没有数据的月份补 0，趋势图不能断点
        Map<YearMonth, BigDecimal> amountByMonth = new TreeMap<>();
        Map<YearMonth, Integer> countByMonth = new TreeMap<>();
        for (SettlementOrder order : orders) {
            if (order.getPeriodStart() == null) {
                continue;
            }
            YearMonth ym = YearMonth.from(order.getPeriodStart());
            amountByMonth.merge(ym, order.getReceivableAmount() == null ? BigDecimal.ZERO : order.getReceivableAmount(), BigDecimal::add);
            countByMonth.merge(ym, 1, Integer::sum);
        }

        List<Map<String, Object>> points = new ArrayList<>(span);
        for (int i = 0; i < span; i++) {
            YearMonth ym = fromMonth.plusMonths(i);
            Map<String, Object> point = new HashMap<>();
            point.put("month", ym.toString());
            point.put("amount", amountByMonth.getOrDefault(ym, BigDecimal.ZERO));
            point.put("orderCount", countByMonth.getOrDefault(ym, 0));
            points.add(point);
        }

        Map<String, Object> vo = new HashMap<>();
        vo.put("clientId", clientId);
        vo.put("months", span);
        vo.put("points", points);
        return vo;
    }

    @Override
    public BigDecimal[] thresholds() {
        String[] parts = StringUtils.defaultIfBlank(thresholdsConfig, "0,10000,50000,200000,1000000").split(",");
        BigDecimal[] values = new BigDecimal[parts.length];
        for (int i = 0; i < parts.length; i++) {
            values[i] = new BigDecimal(parts[i].trim());
        }
        return values;
    }

    /**
     * 金额 → 等级：取满足 total &gt;= threshold 的最大档位。
     * 阈值数组按升序配置（第 1 档通常是 0），配置乱序时也能得出单调结果。
     */
    private int levelOf(BigDecimal total, BigDecimal[] levels) {
        int level = 1;
        for (int i = 0; i < levels.length; i++) {
            if (total.compareTo(levels[i]) >= 0) {
                level = i + 1;
            }
        }
        return level;
    }
}
