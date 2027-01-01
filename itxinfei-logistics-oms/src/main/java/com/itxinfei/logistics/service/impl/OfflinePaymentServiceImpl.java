package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.OfflinePaymentRecord;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.OfflinePaymentRecordMapper;
import com.itxinfei.logistics.mapper.SettlementOrderMapper;
import com.itxinfei.logistics.service.IOfflinePaymentService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 对公转账到账登记与结算单核销服务实现（C18-POD-09，《133》AC-3）。
 *
 * <p>规则全部走 {@code sys_config} 可配（约 30s 热生效）：
 * <ul>
 *   <li>{@code offline.payment.max-amount}：单笔到账上限（默认 10000000.00 元）</li>
 *   <li>{@code offline.payment.required-fields}：录款必填项（默认 receiptNo,payerName,amount,settlementOrderId）</li>
 *   <li>{@code offline.payment.review-enabled}：双人复核开关（默认 true，核销人不得等于录款人）</li>
 * </ul>
 * 不包含任何在线支付通道，只处理财务线下的对公银行回单。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@Slf4j
@Service
public class OfflinePaymentServiceImpl extends ServiceImpl<OfflinePaymentRecordMapper, OfflinePaymentRecord>
        implements IOfflinePaymentService {

    private static final String CONFIG_REVIEW_ENABLED = "offline.payment.review-enabled";
    private static final String CONFIG_MAX_AMOUNT = "offline.payment.max-amount";
    private static final String CONFIG_REQUIRED_FIELDS = "offline.payment.required-fields";
    private static final BigDecimal DEFAULT_MAX_AMOUNT = new BigDecimal("10000000.00");
    private static final Set<String> DEFAULT_REQUIRED_FIELDS = new HashSet<>(Arrays.asList(
            "receiptNo", "payerName", "amount", "settlementOrderId"));

    private final SettlementOrderMapper settlementOrderMapper;

    /** 允许无库/单测场景注入 null，此时全部按默认规则处理 */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    public OfflinePaymentServiceImpl(SettlementOrderMapper settlementOrderMapper) {
        this.settlementOrderMapper = settlementOrderMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OfflinePaymentRecord submit(String receiptNo, String payerName, BigDecimal amount,
                                       Long settlementOrderId, Long operatorId, String remark) {
        Set<String> required = requiredFields();
        String no = StringUtils.trimToNull(receiptNo);
        String payer = StringUtils.trimToNull(payerName);
        if (required.contains("receiptNo") && no == null) {
            throw new XfException("对公回单号不能为空", 400);
        }
        if (required.contains("payerName") && payer == null) {
            throw new XfException("付款方不能为空", 400);
        }
        if (no == null || payer == null) {
            throw new XfException("对公回单号与付款方不能为空", 400);
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new XfException("到账金额必须大于0", 400);
        }
        BigDecimal maxAmount = maxAmount();
        if (amount.compareTo(maxAmount) > 0) {
            throw new XfException("单笔到账金额不能超过 " + maxAmount.toPlainString() + " 元", 400);
        }
        if (required.contains("settlementOrderId") && settlementOrderId == null) {
            throw new XfException("请选择关联结算单", 400);
        }
        if (settlementOrderId != null) {
            mustReceivableSettlement(settlementOrderId);
        }

        // 同租户回单号幂等：重复录款返回既有记录，不新建、不重复核销
        OfflinePaymentRecord existing = findByReceiptNo(no);
        if (existing != null) {
            log.info("[对公到账] 回单号[{}]已登记，重复录款幂等返回: id={}, status={}",
                    no, existing.getId(), existing.getStatus());
            return existing;
        }

        LocalDateTime now = LocalDateTime.now();
        OfflinePaymentRecord entity = new OfflinePaymentRecord();
        entity.setReceiptNo(no);
        entity.setPayerName(payer);
        entity.setAmount(amount);
        entity.setSettlementOrderId(settlementOrderId);
        entity.setStatus(OfflinePaymentRecord.STATUS_PENDING);
        entity.setRemark(StringUtils.trimToNull(remark));
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        try {
            save(entity);
        } catch (DuplicateKeyException e) {
            OfflinePaymentRecord raced = findByReceiptNo(no);
            if (raced != null) {
                log.info("[对公到账] 回单号[{}]并发录款，返回既有记录: id={}", no, raced.getId());
                return raced;
            }
            throw e;
        }
        log.info("[对公到账] 回单号[{}]录款成功，金额={} 元，待财务核销 id={}", no, amount, entity.getId());
        return entity;
    }

    @Override
    public Page<OfflinePaymentRecord> page(Integer page, Integer pageSize, Integer status,
                                           Long settlementOrderId, String keyword) {
        String kw = StringUtils.trimToNull(keyword);
        LambdaQueryWrapper<OfflinePaymentRecord> wrapper = new LambdaQueryWrapper<OfflinePaymentRecord>()
                .eq(status != null, OfflinePaymentRecord::getStatus, status)
                .eq(settlementOrderId != null, OfflinePaymentRecord::getSettlementOrderId, settlementOrderId)
                .and(kw != null, w -> w.like(OfflinePaymentRecord::getReceiptNo, kw)
                        .or().like(OfflinePaymentRecord::getPayerName, kw))
                .orderByDesc(OfflinePaymentRecord::getCreateTime);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OfflinePaymentRecord bindSettlement(Long id, Long settlementOrderId, Long operatorId) {
        OfflinePaymentRecord entity = mustGetPending(id);
        if (settlementOrderId == null) {
            throw new XfException("请选择关联结算单", 400);
        }
        mustReceivableSettlement(settlementOrderId);
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<OfflinePaymentRecord> update = new LambdaUpdateWrapper<OfflinePaymentRecord>()
                .eq(OfflinePaymentRecord::getId, id)
                .eq(OfflinePaymentRecord::getStatus, OfflinePaymentRecord.STATUS_PENDING)
                .set(OfflinePaymentRecord::getSettlementOrderId, settlementOrderId)
                .set(OfflinePaymentRecord::getUpdateBy, operatorId)
                .set(OfflinePaymentRecord::getUpdateTime, now);
        if (baseMapper.update(null, update) == 0) {
            throw new XfException("该回单已处理，无法关联结算单", 400);
        }
        entity.setSettlementOrderId(settlementOrderId);
        entity.setUpdateBy(operatorId);
        entity.setUpdateTime(now);
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int confirm(Long id, Long operatorId, String remark) {
        OfflinePaymentRecord entity = mustGetPending(id);
        if (reviewEnabled() && entity.getCreateBy() != null && operatorId != null
                && entity.getCreateBy().equals(operatorId)) {
            throw new XfException("已开启双人复核，核销人不得与录款人相同", 400);
        }
        if (entity.getSettlementOrderId() == null) {
            throw new XfException("请先关联结算单再核销", 400);
        }
        SettlementOrder settlement = mustReceivableSettlement(entity.getSettlementOrderId());
        if (Integer.valueOf(2).equals(settlement.getStatus())) {
            throw new XfException("结算单已结算，请勿重复核销", 400);
        }

        LocalDateTime now = LocalDateTime.now();
        // 条件更新带 status=PENDING，并发核销只有一方成功；重复核销不重复入账
        LambdaUpdateWrapper<OfflinePaymentRecord> update = new LambdaUpdateWrapper<OfflinePaymentRecord>()
                .eq(OfflinePaymentRecord::getId, id)
                .eq(OfflinePaymentRecord::getStatus, OfflinePaymentRecord.STATUS_PENDING)
                .set(OfflinePaymentRecord::getStatus, OfflinePaymentRecord.STATUS_CONFIRMED)
                .set(OfflinePaymentRecord::getConfirmBy, operatorId)
                .set(OfflinePaymentRecord::getConfirmTime, now)
                .set(OfflinePaymentRecord::getRemark, StringUtils.trimToNull(remark))
                .set(OfflinePaymentRecord::getUpdateBy, operatorId)
                .set(OfflinePaymentRecord::getUpdateTime, now);
        int rows = baseMapper.update(null, update);
        if (rows == 0) {
            log.info("[对公到账] 回单[{}]已核销或已争议，幂等跳过", id);
            return 0;
        }
        // 同事务累加结算单已结算金额；超过应收则置「已结算(2)」，否则「已对账(1)」
        BigDecimal current = settlement.getSettledAmount() == null
                ? BigDecimal.ZERO : settlement.getSettledAmount();
        BigDecimal settled = current.add(entity.getAmount());
        BigDecimal receivable = settlement.getReceivableAmount() == null
                ? BigDecimal.ZERO : settlement.getReceivableAmount();
        int targetStatus = settled.compareTo(receivable) >= 0 ? 2 : 1;
        LambdaUpdateWrapper<SettlementOrder> settlementUpdate = new LambdaUpdateWrapper<SettlementOrder>()
                .eq(SettlementOrder::getId, settlement.getId())
                .ne(SettlementOrder::getStatus, 2)
                .set(SettlementOrder::getSettledAmount, settled)
                .set(SettlementOrder::getStatus, targetStatus)
                .set(SettlementOrder::getUpdateBy, operatorId)
                .set(SettlementOrder::getUpdateTime, now);
        settlementOrderMapper.update(null, settlementUpdate);
        log.info("[对公到账] 回单[{}]核销成功，结算单[{}]已结算={}/应收={}，状态={} 操作人={}",
                id, settlement.getId(), settled, receivable, targetStatus, operatorId);
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int dispute(Long id, Long operatorId, String remark) {
        String reason = StringUtils.trimToNull(remark);
        if (reason == null) {
            throw new XfException("标记有争议必须填写原因", 400);
        }
        mustGetPending(id);
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<OfflinePaymentRecord> update = new LambdaUpdateWrapper<OfflinePaymentRecord>()
                .eq(OfflinePaymentRecord::getId, id)
                .eq(OfflinePaymentRecord::getStatus, OfflinePaymentRecord.STATUS_PENDING)
                .set(OfflinePaymentRecord::getStatus, OfflinePaymentRecord.STATUS_DISPUTED)
                .set(OfflinePaymentRecord::getConfirmBy, operatorId)
                .set(OfflinePaymentRecord::getConfirmTime, now)
                .set(OfflinePaymentRecord::getRemark, reason)
                .set(OfflinePaymentRecord::getUpdateBy, operatorId)
                .set(OfflinePaymentRecord::getUpdateTime, now);
        int rows = baseMapper.update(null, update);
        if (rows > 0) {
            log.warn("[对公到账] 回单[{}]标记争议，操作人={}，原因={}", id, operatorId, reason);
        }
        return rows;
    }

    private OfflinePaymentRecord findByReceiptNo(String receiptNo) {
        return getOne(new LambdaQueryWrapper<OfflinePaymentRecord>()
                .eq(OfflinePaymentRecord::getReceiptNo, receiptNo)
                .last("limit 1"));
    }

    private OfflinePaymentRecord mustGetPending(Long id) {
        if (id == null) {
            throw new XfException("回单记录ID不能为空", 400);
        }
        OfflinePaymentRecord entity = getById(id);
        if (entity == null) {
            throw new XfException("回单记录不存在", 400);
        }
        if (entity.getStatus() == null || entity.getStatus() != OfflinePaymentRecord.STATUS_PENDING) {
            throw new XfException("该回单已核销或已争议，不可再改", 400);
        }
        return entity;
    }

    private SettlementOrder mustReceivableSettlement(Long settlementOrderId) {
        SettlementOrder settlement = settlementOrderMapper.selectById(settlementOrderId);
        if (settlement == null) {
            throw new XfException("关联结算单不存在", 400);
        }
        if (!Integer.valueOf(1).equals(settlement.getDirection())) {
            throw new XfException("仅可核销应收结算单", 400);
        }
        return settlement;
    }

    private boolean reviewEnabled() {
        if (dynamicConfigService == null) {
            return true;
        }
        try {
            return dynamicConfigService.getBoolean(CONFIG_REVIEW_ENABLED, true);
        } catch (Exception e) {
            log.warn("[对公到账] 读取 {} 失败，按开启双人复核处理: {}", CONFIG_REVIEW_ENABLED, e.getMessage());
            return true;
        }
    }

    private BigDecimal maxAmount() {
        if (dynamicConfigService == null) {
            return DEFAULT_MAX_AMOUNT;
        }
        try {
            String value = dynamicConfigService.get(CONFIG_MAX_AMOUNT, DEFAULT_MAX_AMOUNT.toPlainString());
            BigDecimal parsed = new BigDecimal(StringUtils.trimToEmpty(value));
            return parsed.compareTo(BigDecimal.ZERO) > 0 ? parsed : DEFAULT_MAX_AMOUNT;
        } catch (Exception e) {
            log.warn("[对公到账] 读取 {} 失败，按默认上限处理: {}", CONFIG_MAX_AMOUNT, e.getMessage());
            return DEFAULT_MAX_AMOUNT;
        }
    }

    private Set<String> requiredFields() {
        if (dynamicConfigService == null) {
            return DEFAULT_REQUIRED_FIELDS;
        }
        try {
            String value = dynamicConfigService.get(CONFIG_REQUIRED_FIELDS, String.join(",", DEFAULT_REQUIRED_FIELDS));
            Set<String> fields = new HashSet<>();
            for (String item : StringUtils.split(StringUtils.trimToEmpty(value), ',')) {
                String field = item.trim();
                if (!field.isEmpty()) {
                    fields.add(field);
                }
            }
            return fields;
        } catch (Exception e) {
            log.warn("[对公到账] 读取 {} 失败，按默认必填项处理: {}", CONFIG_REQUIRED_FIELDS, e.getMessage());
            return DEFAULT_REQUIRED_FIELDS;
        }
    }
}
