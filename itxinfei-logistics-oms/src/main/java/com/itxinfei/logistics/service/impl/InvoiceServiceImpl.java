package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.FreightBill;
import com.itxinfei.logistics.entity.Invoice;
import com.itxinfei.logistics.mapper.InvoiceMapper;
import com.itxinfei.logistics.service.IFreightBillService;
import com.itxinfei.logistics.service.IInvoiceService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.LocalDateTime;

/**
 * 电子发票 Service 实现（P0-6c 开票模块，据《21》FIN-1.2）
 *
 * <p>金额与客户一律取自关联账单（禁篡改）；不接真实税控，invoice_no 测试环境自编 TEST-+ts。</p>
 */
@Slf4j
@Service
public class InvoiceServiceImpl extends ServiceImpl<InvoiceMapper, Invoice>
        implements IInvoiceService {

    @Autowired
    private IFreightBillService freightBillService;

    @Autowired
    private CustomIdGenerator idGenerator;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Invoice apply(Long billId, Integer type, String taxNo, String mailAddress, Long operatorId) {
        FreightBill bill = freightBillService.getById(billId);
        if (bill == null) {
            log.warn("[发票] 申请失败：账单不存在 billId={}", billId);
            return null;
        }
        // 幂等：同一账单已存在未作废发票则拒绝
        Long exist = baseMapper.selectCount(new LambdaQueryWrapper<Invoice>()
                .eq(Invoice::getBillId, billId)
                .ne(Invoice::getStatus, Invoice.STATUS_VOIDED));
        if (exist != null && exist > 0) {
            log.warn("[发票] 同账单已存在未作废发票，幂等拒绝: billId={}", billId);
            return null;
        }
        Long id = idGenerator.nextId(new Invoice());
        LocalDateTime now = LocalDateTime.now();
        Invoice inv = new Invoice();
        inv.setId(id);
        inv.setBillId(billId);
        inv.setCustomerId(bill.getCustomerId());
        inv.setAmount(bill.getTotalAmount());
        inv.setType(type == null ? Invoice.TYPE_GENERAL : type);
        inv.setStatus(Invoice.STATUS_APPLIED);
        inv.setInvoiceKind(Invoice.KIND_BLUE);
        inv.setTaxNo(taxNo);
        inv.setMailAddress(mailAddress);
        inv.setCreateBy(operatorId);
        inv.setCreateTime(now);
        inv.setUpdateBy(operatorId);
        inv.setUpdateTime(now);
        try {
            baseMapper.insert(inv);
        } catch (DuplicateKeyException e) {
            // 并发下另一笔申请抢先落库：唯一索引 uk_tenant_active_bill 兜住，按幂等拒绝
            log.warn("[发票] 并发重复开票被唯一索引拦下: billId={}", billId);
            return null;
        }
        log.info("[发票] 申请成功: id={}, billId={}, amount={}", id, billId, inv.getAmount());
        return inv;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Invoice submit(Long id, Long operatorId) {
        Invoice inv = baseMapper.selectById(id);
        if (inv == null) {
            return null;
        }
        // 合法前置：1待申请 → 2已申请（2026-12-10 补，修复状态机断链）
        if (inv.getStatus() == null || inv.getStatus() != Invoice.STATUS_APPLIED) {
            log.warn("[发票] 提交失败：状态非待申请 id={}, status={}", id, inv.getStatus());
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        Invoice upd = new Invoice();
        upd.setId(id);
        upd.setStatus(Invoice.STATUS_REQUESTED);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        inv.setStatus(Invoice.STATUS_REQUESTED);
        log.info("[发票] 提交成功: id={} (1→2)", id);
        return inv;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Invoice issue(Long id, Long operatorId) {
        Invoice inv = baseMapper.selectById(id);
        if (inv == null) {
            return null;
        }
        // 合法前置：1待申请 或 2已申请 → 3已开具
        if (inv.getStatus() == null
                || (inv.getStatus() != Invoice.STATUS_APPLIED && inv.getStatus() != Invoice.STATUS_REQUESTED)) {
            log.warn("[发票] 开具失败：状态非待申请/已申请 id={}, status={}", id, inv.getStatus());
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        Invoice upd = new Invoice();
        upd.setId(id);
        upd.setInvoiceNo("TEST-" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")));
        upd.setStatus(Invoice.STATUS_ISSUED);
        upd.setInvoiceTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        inv.setInvoiceNo(upd.getInvoiceNo());
        inv.setStatus(Invoice.STATUS_ISSUED);
        inv.setInvoiceTime(now);
        log.info("[发票] 开具成功: id={}, invoiceNo={}", id, upd.getInvoiceNo());
        return inv;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Invoice redIssue(Long originalId, String reason, Long operatorId) {
        if (originalId == null) {
            throw new IllegalArgumentException("原发票 id 必填");
        }
        if (StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException("红冲原因必填");
        }
        Invoice origin = baseMapper.selectById(originalId);
        if (origin == null) {
            log.warn("[发票] 红冲失败：原发票不存在 originalId={}", originalId);
            return null;
        }
        // 红票不可再红冲：红字发票只能作废，冲销链到此为止
        if (origin.getInvoiceKind() != null && origin.getInvoiceKind() == Invoice.KIND_RED) {
            log.warn("[发票] 红冲失败：红字发票不能再红冲 originalId={}", originalId);
            return null;
        }
        // 只有已开具/已邮寄的蓝票可冲；待申请/已作废/已红冲都没有可冲的税务事实
        if (origin.getStatus() == null
                || (origin.getStatus() != Invoice.STATUS_ISSUED && origin.getStatus() != Invoice.STATUS_MAILED)) {
            log.warn("[发票] 红冲失败：原票状态非已开具/已邮寄 originalId={}, status={}", originalId, origin.getStatus());
            return null;
        }
        // 一蓝一红：同一蓝票只允许一张未作废红票，重复点击幂等拒绝
        Long redExist = baseMapper.selectCount(new LambdaQueryWrapper<Invoice>()
                .eq(Invoice::getOriginalInvoiceId, originalId)
                .ne(Invoice::getStatus, Invoice.STATUS_VOIDED));
        if (redExist != null && redExist > 0) {
            log.warn("[发票] 原票已有未作废红票，红冲幂等拒绝: originalId={}", originalId);
            return null;
        }
        LocalDateTime now = LocalDateTime.now();

        // 先原子抢占原票（仅当仍为已开具/已邮寄才置已红冲）；并发/重复点击只有一条能抢到。
        // 顺序要求：必须先释放原票对 active_bill_id 的占用，再插同 bill_id 的红票，否则会被 uk_tenant_active_bill 拦下。
        Invoice originUpd = new Invoice();
        originUpd.setStatus(Invoice.STATUS_RED);
        originUpd.setUpdateBy(operatorId);
        originUpd.setUpdateTime(now);
        LambdaUpdateWrapper<Invoice> claimWrapper = new LambdaUpdateWrapper<>();
        claimWrapper.eq(Invoice::getId, originalId)
                .in(Invoice::getStatus, Invoice.STATUS_ISSUED, Invoice.STATUS_MAILED);
        if (baseMapper.update(originUpd, claimWrapper) <= 0) {
            log.warn("[发票] 红冲失败：原票状态已变更（并发或重复点击）originalId={}", originalId);
            return null;
        }

        Invoice red = new Invoice();
        red.setId(idGenerator.nextId(new Invoice()));
        red.setBillId(origin.getBillId());
        red.setCustomerId(origin.getCustomerId());
        // 金额口径唯一：红票 = -原票金额。原票金额列一律不改（单据不可变红线）
        red.setAmount(origin.getAmount() == null ? null : origin.getAmount().negate());
        red.setType(origin.getType());
        red.setStatus(Invoice.STATUS_ISSUED);
        red.setInvoiceKind(Invoice.KIND_RED);
        red.setOriginalInvoiceId(originalId);
        red.setRedReason(reason.trim());
        red.setTaxNo(origin.getTaxNo());
        red.setMailAddress(origin.getMailAddress());
        red.setInvoiceNo("TEST-R-" + now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")));
        red.setInvoiceTime(now);
        red.setCreateBy(operatorId);
        red.setCreateTime(now);
        red.setUpdateBy(operatorId);
        red.setUpdateTime(now);
        try {
            baseMapper.insert(red);
        } catch (DuplicateKeyException e) {
            // 并发下另一笔红冲抢先落库：唯一索引 uk_tenant_active_bill 兜住。
            // 必须回滚：上面已把原票 CAS 成「已红冲」，若照常提交会留下无红票的「已红冲」原票（R-oms-svc-001）
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            log.warn("[发票] 并发重复红冲被唯一索引拦下，本次回滚: originalId={}", originalId);
            return null;
        }
        origin.setStatus(Invoice.STATUS_RED);

        log.info("[发票] 红冲成功: originalId={}, redId={}, redAmount={}", originalId, red.getId(), red.getAmount());
        return red;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean mail(Long id, Long operatorId) {
        Invoice inv = baseMapper.selectById(id);
        if (inv == null || inv.getStatus() == null || inv.getStatus() != Invoice.STATUS_ISSUED) {
            log.warn("[发票] 邮寄失败：发票不存在或状态非已开具 id={}", id);
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        Invoice upd = new Invoice();
        upd.setId(id);
        upd.setStatus(Invoice.STATUS_MAILED);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[发票] 邮寄成功: id={} (3→4)", id);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean voidInvoice(Long id, String reason, Long operatorId) {
        if (StringUtils.isBlank(reason)) {
            throw new IllegalArgumentException("作废原因必填");
        }
        Invoice inv = baseMapper.selectById(id);
        if (inv == null || inv.getStatus() == null || inv.getStatus() == Invoice.STATUS_VOIDED) {
            log.warn("[发票] 作废失败：发票不存在或已作废 id={}", id);
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        Invoice upd = new Invoice();
        upd.setId(id);
        upd.setStatus(Invoice.STATUS_VOIDED);
        upd.setVoidReason(reason.trim());
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[发票] 作废成功: id={} →5, reason={}", id, reason);
        return true;
    }

    @Override
    public Page<Invoice> page(Integer page, Integer pageSize, String customerId, Integer status) {
        Page<Invoice> p = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<Invoice> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StringUtils.isNotBlank(customerId), Invoice::getCustomerId, customerId)
                .eq(status != null, Invoice::getStatus, status)
                .orderByDesc(Invoice::getCreateTime);
        return baseMapper.selectPage(p, wrapper);
    }
}
