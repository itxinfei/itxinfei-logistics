package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CarrierPayableBill;
import com.itxinfei.logistics.entity.PayablePayment;
import com.itxinfei.logistics.mapper.CarrierPayableBillMapper;
import com.itxinfei.logistics.mapper.PayablePaymentMapper;
import com.itxinfei.logistics.service.IPayablePaymentService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 应付付款单实现（FEAT-015）
 *
 * <p>D-27：审批通过≠打款，系统内不发生资金流；「已支付」＝线下对公转账完成的登记留痕。</p>
 */
@Slf4j
@Service
public class PayablePaymentServiceImpl extends ServiceImpl<PayablePaymentMapper, PayablePayment>
        implements IPayablePaymentService {

    @Autowired
    private CustomIdGenerator idGenerator;

    @Autowired
    private CarrierPayableBillMapper billMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PayablePayment apply(Long billId, Long operatorId) {
        if (billId == null) {
            throw new IllegalArgumentException("对账单id不能为空");
        }
        CarrierPayableBill bill = billMapper.selectById(billId);
        if (bill == null) {
            throw new IllegalArgumentException("对账单不存在");
        }
        if (bill.getStatus() == null || bill.getStatus() != CarrierPayableBill.STATUS_CONFIRMED) {
            throw new IllegalArgumentException("对账单未确认，不能申请付款");
        }
        // 月结闸口：已关账的对账单不得再发起付款申请（《139》m3=freeze_all）
        if (bill.getLockStatus() != null && bill.getLockStatus() == CarrierPayableBill.LOCK_STATUS_LOCKED) {
            log.warn("[付款单] 对账单已锁定，拒绝申请付款: billId={}, billNo={}", billId, bill.getBillNo());
            throw new XfException("对账单已锁定（已关账），请先反锁后再申请付款", 400);
        }

        // 防重复付款：同一张账单只允许一张「未作废」付款单；并发撞单时幂等返回既有单
        PayablePayment existed = lambdaQuery()
                .eq(PayablePayment::getBillId, billId)
                .ne(PayablePayment::getStatus, PayablePayment.STATUS_CANCELLED)
                .orderByDesc(PayablePayment::getId)
                .last("limit 1")
                .one();
        if (existed != null) {
            log.info("[付款单] 对账单[{}]已存在付款单，幂等返回: paymentNo={}, status={}",
                    billId, existed.getPaymentNo(), existed.getStatus());
            return existed;
        }

        Long id = idGenerator.nextId(new PayablePayment());
        LocalDateTime now = LocalDateTime.now();
        PayablePayment payment = new PayablePayment();
        payment.setId(id);
        payment.setPaymentNo("PP" + id);
        payment.setBillId(billId);
        payment.setCarrierId(bill.getCarrierId());
        payment.setAmount(bill.getTotalAmount());
        payment.setStatus(PayablePayment.STATUS_APPLYING);
        payment.setApplyBy(operatorId);
        payment.setApplyTime(now);
        payment.setCreateBy(operatorId);
        payment.setCreateTime(now);
        payment.setUpdateBy(operatorId);
        payment.setUpdateTime(now);
        try {
            baseMapper.insert(payment);
        } catch (DuplicateKeyException e) {
            log.info("[付款单] 对账单[{}]付款单已由并发请求生成，幂等返回", billId);
            return lambdaQuery().eq(PayablePayment::getBillId, billId)
                    .ne(PayablePayment::getStatus, PayablePayment.STATUS_CANCELLED)
                    .orderByDesc(PayablePayment::getId).last("limit 1").one();
        }
        log.info("[付款单] 申请成功: paymentNo={}, billId={}, 金额={}", payment.getPaymentNo(), billId, payment.getAmount());
        return payment;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean approve(Long id, Long operatorId) {
        PayablePayment payment = baseMapper.selectById(id);
        if (payment == null || payment.getStatus() == null
                || payment.getStatus() != PayablePayment.STATUS_APPLYING) {
            log.warn("[付款单] 批准失败：不存在或状态非待审批: id={}, status={}",
                    id, payment == null ? null : payment.getStatus());
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        PayablePayment upd = new PayablePayment();
        upd.setId(id);
        upd.setStatus(PayablePayment.STATUS_APPROVED);
        upd.setApproveBy(operatorId);
        upd.setApproveTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[付款单] 批准成功: id={}, paymentNo={}, 操作人={}", id, payment.getPaymentNo(), operatorId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean pay(Long id, String payVoucher, Long operatorId) {
        PayablePayment payment = baseMapper.selectById(id);
        if (payment == null || payment.getStatus() == null
                || payment.getStatus() != PayablePayment.STATUS_APPROVED) {
            throw new IllegalArgumentException("付款单状态非已批准，不能登记打款");
        }
        if (StringUtils.isBlank(payVoucher)) {
            // 「已支付」必须有凭据：没回单号的打款登记等于无凭证销账
            throw new IllegalArgumentException("请填写线下打款凭证号（银行回单号）");
        }
        LocalDateTime now = LocalDateTime.now();
        // 条件更新（CAS）：并发/重复登记只有一方能把 APPROVED 推到 PAID，后到者抛错回滚，
        // 避免覆盖他人刚登记的回单号/付款人、或把非应付状态的账单刷成已付（R-oms-svc-002）
        PayablePayment upd = new PayablePayment();
        upd.setStatus(PayablePayment.STATUS_PAID);
        upd.setPayBy(operatorId);
        upd.setPayTime(now);
        upd.setPayVoucher(StringUtils.trim(payVoucher));
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        boolean paymentUpdated = baseMapper.update(upd, new LambdaUpdateWrapper<PayablePayment>()
                .eq(PayablePayment::getId, id)
                .eq(PayablePayment::getStatus, PayablePayment.STATUS_APPROVED)) > 0;
        if (!paymentUpdated) {
            throw new IllegalArgumentException("付款单状态已变更（并发或重复登记），请刷新后重试");
        }

        // 账单置为已付款（账单自身没有支付字段，状态即支付结果）；同样带前置状态条件
        CarrierPayableBill billUpd = new CarrierPayableBill();
        billUpd.setStatus(CarrierPayableBill.STATUS_PAID);
        billUpd.setUpdateBy(operatorId);
        billUpd.setUpdateTime(now);
        boolean billUpdated = billMapper.update(billUpd, new LambdaUpdateWrapper<CarrierPayableBill>()
                .eq(CarrierPayableBill::getId, payment.getBillId())
                .in(CarrierPayableBill::getStatus,
                        CarrierPayableBill.STATUS_PENDING, CarrierPayableBill.STATUS_CONFIRMED)) > 0;
        if (!billUpdated) {
            throw new IllegalArgumentException("账单状态已变更，不能重复销账");
        }

        log.info("[付款单] 线下打款登记成功: id={}, paymentNo={}, 回单号={}, 操作人={}",
                id, payment.getPaymentNo(), payVoucher, operatorId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(Long id, Long operatorId) {
        PayablePayment payment = baseMapper.selectById(id);
        if (payment == null) {
            log.warn("[付款单] 作废失败：单据不存在: id={}", id);
            return false;
        }
        Integer status = payment.getStatus();
        if (status == null
                || (status != PayablePayment.STATUS_APPLYING && status != PayablePayment.STATUS_APPROVED)) {
            log.warn("[付款单] 作废失败：状态不允许作废: id={}, status={}", id, status);
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        PayablePayment upd = new PayablePayment();
        upd.setId(id);
        upd.setStatus(PayablePayment.STATUS_CANCELLED);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[付款单] 作废成功: id={}, paymentNo={}, 原状态={}, 操作人={}",
                id, payment.getPaymentNo(), status, operatorId);
        return true;
    }

    @Override
    public IPage<PayablePayment> page(Integer page, Integer pageSize, String paymentNo,
                                      Long carrierId, Long billId, Integer status) {
        return lambdaQuery()
                .like(StringUtils.isNotBlank(paymentNo), PayablePayment::getPaymentNo, paymentNo)
                .eq(carrierId != null, PayablePayment::getCarrierId, carrierId)
                .eq(billId != null, PayablePayment::getBillId, billId)
                .eq(status != null, PayablePayment::getStatus, status)
                .orderByDesc(PayablePayment::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }
}
