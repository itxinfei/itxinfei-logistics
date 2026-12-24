package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.PriceAgreement;
import com.itxinfei.logistics.entity.Quotation;
import com.itxinfei.logistics.entity.QuotationItem;
import com.itxinfei.logistics.mapper.QuotationItemMapper;
import com.itxinfei.logistics.mapper.QuotationMapper;
import com.itxinfei.logistics.service.IPriceAgreementService;
import com.itxinfei.logistics.service.IQuotationService;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 报价单服务实现（FEAT-003 报价单与协议价管理）
 */
@Slf4j
@Service
public class QuotationServiceImpl extends ServiceImpl<QuotationMapper, Quotation>
        implements IQuotationService {

    @Autowired
    private QuotationItemMapper quotationItemMapper;

    @Autowired
    private IPriceAgreementService priceAgreementService;

    private static final DateTimeFormatter NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Quotation saveQuotation(Quotation quotation, Long operator) {
        LocalDateTime now = LocalDateTime.now();
        if (quotation.getId() != null) {
            // 编辑路径锁主单行：明细是「全删重插」，并发保存同一单会互相删插导致重复/丢失明细，
            // FOR UPDATE 让后到的事务等先提交后再读，串行化同一单的编辑（新建路径靠 uk 撞键换号兜底）
            Quotation db = getBaseMapper().selectOne(new LambdaQueryWrapper<Quotation>()
                    .eq(Quotation::getId, quotation.getId()).last("FOR UPDATE"));
            if (db == null) {
                throw new IllegalArgumentException("报价单不存在");
            }
            if (db.getStatus() != null && db.getStatus() == Quotation.STATUS_CONVERTED) {
                throw new IllegalArgumentException("该报价单已转为协议价，价格条款不可再修改");
            }
        }
        validateTerms(quotation);
        boolean isNew = quotation.getId() == null;
        if (isNew) {
            quotation.setStatus(Quotation.STATUS_DRAFT);
            quotation.setCreateBy(operator);
            quotation.setCreateTime(now);
        }
        quotation.setUpdateBy(operator);
        quotation.setUpdateTime(now);

        // uk_tenant_no：并发下 4 位随机可能撞号，撞了换号重试；主键 ASSIGN_ID 每次 insert 会发新 id，重试需复位
        int maxAttempts = 3;
        for (int attempt = 1; ; attempt++) {
            if (isNew) {
                quotation.setId(null);
                quotation.setQuotationNo(generateQuotationNo(LocalDateTime.now()));
            }
            try {
                saveOrUpdate(quotation);
                break;
            } catch (DuplicateKeyException e) {
                if (!isNew || attempt >= maxAttempts) {
                    log.info("[报价单] 保存撞唯一键: id={}, no={}", quotation.getId(), quotation.getQuotationNo());
                    throw new IllegalArgumentException("报价单号冲突，请重试");
                }
                log.info("[报价单] 单号撞键换号重试: 第{}次, no={}", attempt, quotation.getQuotationNo());
            }
        }

        // 明细全量替换（仅未转协议的单可改明细）
        LambdaQueryWrapper<QuotationItem> del = new LambdaQueryWrapper<>();
        del.eq(QuotationItem::getQuotationId, quotation.getId());
        quotationItemMapper.delete(del);
        List<QuotationItem> items = quotation.getItems();
        BigDecimal total = BigDecimal.ZERO;
        if (items != null && !items.isEmpty()) {
            int sort = 1;
            for (QuotationItem item : items) {
                item.setId(null);
                item.setQuotationId(quotation.getId());
                item.setSortNo(item.getSortNo() == null ? sort : item.getSortNo());
                if (item.getAmount() != null) {
                    total = total.add(item.getAmount());
                }
                quotationItemMapper.insert(item);
                sort++;
            }
        }
        quotation.setTotalAmount(total.compareTo(BigDecimal.ZERO) == 0 ? null : total);
        updateById(quotation);
        log.info("[报价单] 落库 id={} no={} memberId={} 状态={} 明细{}行 操作人={}",
                quotation.getId(), quotation.getQuotationNo(), quotation.getMemberId(),
                quotation.getStatus(), items == null ? 0 : items.size(), operator);
        return quotation;
    }

    @Override
    public Page<Quotation> page(Integer page, Integer pageSize, String memberId, Integer status, String keyword) {
        int p = page == null || page < 1 ? 1 : page;
        int ps = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 500);
        LambdaQueryWrapper<Quotation> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.isNotBlank(memberId)) {
            wrapper.eq(Quotation::getMemberId, memberId);
        }
        if (status != null) {
            wrapper.eq(Quotation::getStatus, status);
        }
        if (StringUtils.isNotBlank(keyword)) {
            wrapper.and(w -> w.like(Quotation::getQuotationNo, keyword)
                    .or().like(Quotation::getMemberName, keyword));
        }
        wrapper.orderByDesc(Quotation::getId);
        return this.page(new Page<>(PageQuery.normalizePage(p, ps), PageQuery.normalizeSize(p, ps)), wrapper);
    }

    @Override
    public Quotation detail(Long id) {
        Quotation quotation = getById(id);
        if (quotation == null) {
            return null;
        }
        LambdaQueryWrapper<QuotationItem> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(QuotationItem::getQuotationId, id).orderByAsc(QuotationItem::getSortNo);
        quotation.setItems(quotationItemMapper.selectList(wrapper));
        return quotation;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long convertToAgreement(Long id, Long operator) {
        Quotation quotation = getById(id);
        if (quotation == null) {
            throw new IllegalArgumentException("报价单不存在");
        }
        if (quotation.getStatus() != null && quotation.getStatus() == Quotation.STATUS_CONVERTED) {
            throw new IllegalStateException("该报价单已转为协议价（agreementId="
                    + quotation.getAgreementId() + "），请勿重复操作");
        }
        validateTerms(quotation);

        PriceAgreement agreement = new PriceAgreement();
        agreement.setMemberId(quotation.getMemberId());
        agreement.setLineId(quotation.getLineId());
        agreement.setGoodsTypeId(quotation.getGoodsTypeId());
        agreement.setPriceType(quotation.getPriceType());
        agreement.setWeightMin(quotation.getWeightMin());
        agreement.setWeightMax(quotation.getWeightMax());
        agreement.setPrice(quotation.getPrice());
        agreement.setDiscount(quotation.getDiscount());
        agreement.setEffectiveFrom(quotation.getEffectiveFrom());
        agreement.setEffectiveTo(quotation.getEffectiveTo());
        agreement.setRemark(quotation.getRemark());
        PriceAgreement saved = priceAgreementService.saveAgreement(agreement, operator);

        quotation.setAgreementId(saved.getId());
        quotation.setStatus(Quotation.STATUS_CONVERTED);
        quotation.setUpdateBy(operator);
        quotation.setUpdateTime(LocalDateTime.now());
        updateById(quotation);
        log.info("[报价单] 转协议价 quotationId={} no={} → agreementId={} 客户={} 单价={}×折扣{} 有效期 {}~{}",
                quotation.getId(), quotation.getQuotationNo(), saved.getId(), quotation.getMemberId(),
                quotation.getPrice(), quotation.getDiscount(),
                quotation.getEffectiveFrom(), quotation.getEffectiveTo());
        return saved.getId();
    }

    @Override
    public boolean voidQuotation(Long id, Long operator) {
        Quotation db = getById(id);
        if (db == null || db.getStatus() == null || db.getStatus() != Quotation.STATUS_DRAFT) {
            return false;
        }
        db.setStatus(Quotation.STATUS_VOID);
        db.setUpdateBy(operator);
        db.setUpdateTime(LocalDateTime.now());
        updateById(db);
        log.info("[报价单] 作废 id={} no={} 操作人={}", id, db.getQuotationNo(), operator);
        return true;
    }

    /** 价格条款校验：新增与转协议共用，口径与 PriceAgreementServiceImpl#saveAgreement 对齐并补齐按吨必须给重量段下限 */
    private void validateTerms(Quotation quotation) {
        if (quotation == null || StringUtils.isBlank(quotation.getMemberId())) {
            throw new IllegalArgumentException("客户不能为空（散客 GUEST 不适用报价/协议价）");
        }
        if (quotation.getPriceType() == null) {
            quotation.setPriceType(Quotation.PRICE_TYPE_PER_WAYBILL);
        }
        if (quotation.getPrice() == null || quotation.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("单价必须大于 0");
        }
        if (quotation.getDiscount() == null) {
            quotation.setDiscount(BigDecimal.ONE);
        }
        if (quotation.getDiscount().compareTo(BigDecimal.ZERO) <= 0
                || quotation.getDiscount().compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("折扣须在 (0,1] 区间（0.90=9折，1.00=无折扣）");
        }
        if (quotation.getEffectiveFrom() == null) {
            throw new IllegalArgumentException("生效日期不能为空");
        }
        if (quotation.getEffectiveTo() != null
                && quotation.getEffectiveTo().isBefore(quotation.getEffectiveFrom())) {
            throw new IllegalArgumentException("失效日期不能早于生效日期");
        }
        if (quotation.getWeightMin() != null && quotation.getWeightMax() != null
                && quotation.getWeightMax().compareTo(quotation.getWeightMin()) < 0) {
            throw new IllegalArgumentException("重量段上限不能小于下限");
        }
        if (quotation.getPriceType() == Quotation.PRICE_TYPE_PER_TON
                && quotation.getWeightMin() == null) {
            throw new IllegalArgumentException("按吨计价必须填写重量段下限，否则任意重量都会命中该报价");
        }
    }

    /** 报价单号：Q + yyyyMMddHHmmss + 4 位随机；同租户唯一键兜底冲突 */
    private String generateQuotationNo(LocalDateTime now) {
        return "Q" + NO_FORMAT.format(now)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}
