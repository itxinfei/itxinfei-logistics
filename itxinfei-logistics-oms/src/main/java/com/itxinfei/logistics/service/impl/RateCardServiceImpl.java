package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.FeeItem;
import com.itxinfei.logistics.entity.RateCard;
import com.itxinfei.logistics.entity.RateCardItem;
import com.itxinfei.logistics.mapper.RateCardItemMapper;
import com.itxinfei.logistics.mapper.RateCardMapper;
import com.itxinfei.logistics.service.IFeeItemService;
import com.itxinfei.logistics.service.IRateCardService;
import com.itxinfei.logistics.service.dto.RateCardPriceResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 费率卡服务实现（FEAT-004）
 *
 * <p>计价优先级：客户协议价 &gt; 费率卡（本服务）&gt; Drools 默认规则。
 * 重量段两端都含，命中多条取「下限最小」的一条——1kg 落「1kg 以内」段、
 * 1.01kg 落下一段，边界无跳档、结果唯一。</p>
 */
@Slf4j
@Service
public class RateCardServiceImpl extends ServiceImpl<RateCardMapper, RateCard> implements IRateCardService {

    /** 候选卡加载上限（已发布卡数量级可控；超出视为配置异常，需拆分租户/区域） */
    private static final int CANDIDATE_LIMIT = 200;

    @Autowired
    private RateCardItemMapper rateCardItemMapper;

    @Autowired
    private IFeeItemService feeItemService;

    // ------------------------------------------------------------------
    // 管理端 CRUD
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public RateCard saveCard(RateCard card, List<RateCardItem> items, Long operator) {
        validateCard(card);
        if (card.getId() == null) {
            long exists = count(new LambdaQueryWrapper<RateCard>()
                    .eq(RateCard::getCardNo, card.getCardNo()));
            if (exists > 0) {
                throw new IllegalArgumentException("费率卡编号已存在：" + card.getCardNo());
            }
            if (card.getStatus() == null) {
                card.setStatus(RateCard.STATUS_DRAFT);
            }
            card.setCreateBy(operator);
            card.setCreateTime(LocalDateTime.now());
        } else {
            // 编辑路径锁主卡行：明细是「全删重插」，并发保存同一卡会互相删插导致重复/丢失明细，
            // FOR UPDATE 让后到的事务等先提交后再读，串行化同一卡的编辑（新建路径靠 uk_card_no 兜底）
            RateCard db = getBaseMapper().selectOne(new LambdaQueryWrapper<RateCard>()
                    .eq(RateCard::getId, card.getId()).last("FOR UPDATE"));
            if (db == null) {
                throw new IllegalArgumentException("费率卡不存在或已删除");
            }
        }
        card.setUpdateBy(operator);
        card.setUpdateTime(LocalDateTime.now());
        try {
            saveOrUpdate(card);
        } catch (DuplicateKeyException e) {
            // 并发新建撞 uk_card_no：按业务提示返回，不抛 500
            throw new IllegalArgumentException("费率卡编号已存在：" + card.getCardNo());
        }

        // 明细整体覆盖：清理该卡旧明细（逻辑删），再逐条插入
        rateCardItemMapper.delete(new LambdaQueryWrapper<RateCardItem>()
                .eq(RateCardItem::getCardId, card.getId()));
        if (items != null && !items.isEmpty()) {
            List<RateCardItem> normalized = normalizeItems(card.getId(), items, operator);
            for (RateCardItem item : normalized) {
                rateCardItemMapper.insert(item);
            }
            validateItems(normalized, false);
        }
        log.info("[费率卡] 保存 id={} cardNo={} 明细={} 操作人={}",
                card.getId(), card.getCardNo(), items == null ? 0 : items.size(), operator);
        return card;
    }

    @Override
    public boolean publish(Long id, Long operator) {
        RateCard card = getById(id);
        if (card == null) {
            return false;
        }
        List<RateCardItem> items = listItems(id);
        validateItems(items, true);
        card.setStatus(RateCard.STATUS_PUBLISHED);
        card.setUpdateBy(operator);
        card.setUpdateTime(LocalDateTime.now());
        updateById(card);
        log.info("[费率卡] 发布 id={} cardNo={} 明细={} 操作人={}", id, card.getCardNo(), items.size(), operator);
        return true;
    }

    @Override
    public boolean disable(Long id, Long operator) {
        RateCard card = getById(id);
        if (card == null) {
            return false;
        }
        card.setStatus(RateCard.STATUS_DISABLED);
        card.setUpdateBy(operator);
        card.setUpdateTime(LocalDateTime.now());
        updateById(card);
        log.info("[费率卡] 停用 id={} cardNo={} 操作人={}", id, card.getCardNo(), operator);
        return true;
    }

    @Override
    public boolean enable(Long id, Long operator) {
        RateCard card = getById(id);
        if (card == null) {
            return false;
        }
        List<RateCardItem> items = listItems(id);
        validateItems(items, true);
        card.setStatus(RateCard.STATUS_PUBLISHED);
        card.setUpdateBy(operator);
        card.setUpdateTime(LocalDateTime.now());
        updateById(card);
        log.info("[费率卡] 启用 id={} cardNo={} 操作人={}", id, card.getCardNo(), operator);
        return true;
    }

    @Override
    public Page<RateCard> page(Integer page, Integer pageSize, String keyword, Integer status, String receiverCityId) {
        int p = page == null || page < 1 ? 1 : page;
        int ps = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 500);
        LambdaQueryWrapper<RateCard> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.isNotBlank(keyword)) {
            wrapper.and(w -> w.like(RateCard::getCardNo, keyword.trim())
                    .or().like(RateCard::getCardName, keyword.trim()));
        }
        if (status != null) {
            wrapper.eq(RateCard::getStatus, status);
        }
        if (StringUtils.isNotBlank(receiverCityId)) {
            wrapper.eq(RateCard::getReceiverCityId, receiverCityId.trim());
        }
        wrapper.orderByDesc(RateCard::getId);
        return this.page(new Page<>(PageQuery.normalizePage(p, ps), PageQuery.normalizeSize(p, ps)), wrapper);
    }

    @Override
    public List<RateCardItem> listItems(Long cardId) {
        if (cardId == null) {
            return new ArrayList<>();
        }
        List<RateCardItem> items = rateCardItemMapper.selectList(new LambdaQueryWrapper<RateCardItem>()
                .eq(RateCardItem::getCardId, cardId)
                .orderByAsc(RateCardItem::getItemType)
                .orderByAsc(RateCardItem::getSeq)
                .orderByAsc(RateCardItem::getId));
        return items == null ? new ArrayList<>() : items;
    }

    // ------------------------------------------------------------------
    // 计费衔接
    // ------------------------------------------------------------------

    @Override
    public RateCardPriceResult matchAndCalc(OrderDTO orderDTO) {
        if (orderDTO == null || orderDTO.getOrderCargoDto() == null
                || orderDTO.getOrderCargoDto().getTotalWeight() == null
                || orderDTO.getOrderCargoDto().getTotalWeight().compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal weight = orderDTO.getOrderCargoDto().getTotalWeight();
        LocalDate date = orderDTO.getCreateTime() != null ? orderDTO.getCreateTime().toLocalDate() : LocalDate.now();
        String cityId = trimToNull(orderDTO.getReceiverCityId());
        String countyId = trimToNull(orderDTO.getReceiverCountyId());

        List<RateCard> candidates = this.list(new LambdaQueryWrapper<RateCard>()
                .eq(RateCard::getStatus, RateCard.STATUS_PUBLISHED)
                .le(RateCard::getEffectiveFrom, date)
                .and(w -> w.isNull(RateCard::getEffectiveTo).or().ge(RateCard::getEffectiveTo, date))
                .last("LIMIT " + CANDIDATE_LIMIT));
        if (candidates.isEmpty()) {
            return null;
        }

        // 区域匹配：区/县精确 > 仅城市 > 不限区域；同级取 id 最新
        List<RateCard> matched = new ArrayList<>();
        for (RateCard card : candidates) {
            String cardCity = trimToNull(card.getReceiverCityId());
            String cardCounty = trimToNull(card.getReceiverCountyId());
            if (cardCity != null && !cardCity.equals(cityId)) {
                continue;
            }
            if (cardCounty != null && !cardCounty.equals(countyId)) {
                continue;
            }
            matched.add(card);
        }
        if (matched.isEmpty()) {
            return null;
        }
        matched.sort(Comparator
                .comparingInt((RateCard c) -> specificity(c, cityId, countyId)).reversed()
                .thenComparing(Comparator.comparing(RateCard::getId).reversed()));

        Map<Long, List<RateCardItem>> itemsByCard = new HashMap<>();
        for (RateCard card : matched) {
            itemsByCard.put(card.getId(), listItems(card.getId()));
        }

        for (RateCard card : matched) {
            RateCardItem base = matchBaseItem(itemsByCard.get(card.getId()), weight);
            if (base == null) {
                continue;
            }
            BigDecimal amount = calcBase(base, weight);
            RateCardPriceResult result = new RateCardPriceResult();
            result.setCardId(card.getId());
            result.setCardNo(card.getCardNo());
            result.setAmount(amount);
            result.setFees(calcFees(itemsByCard.get(card.getId()), amount));
            log.info("[费率卡] 计费命中 cardId={} cardNo={} 重量={}kg 运费={} 附加费={} 项",
                    card.getId(), card.getCardNo(), weight, amount, result.getFees().size());
            return result;
        }
        return null;
    }

    /**
     * 命中重量段：两端都含；多条命中取「下限最小」的一条（低段优先），
     * 保证 1kg 落「1kg 以内」、1.01kg 落下一段，杜绝跳档。
     */
    private RateCardItem matchBaseItem(List<RateCardItem> items, BigDecimal weight) {
        RateCardItem hit = null;
        for (RateCardItem item : items) {
            if (item.getItemType() == null || item.getItemType() != RateCardItem.TYPE_BASE) {
                continue;
            }
            BigDecimal min = item.getWeightMin() == null ? BigDecimal.ZERO : item.getWeightMin();
            BigDecimal max = item.getWeightMax();
            if (weight.compareTo(min) < 0 || (max != null && weight.compareTo(max) > 0)) {
                continue;
            }
            if (hit == null || compareMin(item, hit) < 0) {
                hit = item;
            }
        }
        return hit;
    }

    private int compareMin(RateCardItem a, RateCardItem b) {
        BigDecimal am = a.getWeightMin() == null ? BigDecimal.ZERO : a.getWeightMin();
        BigDecimal bm = b.getWeightMin() == null ? BigDecimal.ZERO : b.getWeightMin();
        return am.compareTo(bm);
    }

    private BigDecimal calcBase(RateCardItem base, BigDecimal weight) {
        BigDecimal discount = base.getDiscount() == null ? BigDecimal.ONE : base.getDiscount();
        BigDecimal amount = base.getPrice();
        if (base.getPriceType() != null && base.getPriceType() == RateCardItem.PRICE_TYPE_PER_TON) {
            amount = amount.multiply(weight);
        }
        return amount.multiply(discount).setScale(2, RoundingMode.HALF_UP);
    }

    private List<RateCardPriceResult.FeeAmount> calcFees(List<RateCardItem> items, BigDecimal baseAmount) {
        Map<String, String> feeNames = loadFeeNames();
        List<RateCardPriceResult.FeeAmount> fees = new ArrayList<>();
        for (RateCardItem item : items) {
            if (item.getItemType() == null || item.getItemType() != RateCardItem.TYPE_FEE
                    || StringUtils.isBlank(item.getFeeCode())) {
                continue;
            }
            BigDecimal amount = null;
            String basis = null;
            if (item.getCalcType() != null && item.getCalcType() == FeeItem.CALC_TYPE_FIXED
                    && item.getFixedAmount() != null) {
                amount = item.getFixedAmount().setScale(2, RoundingMode.HALF_UP);
                basis = "固定金额 " + amount.toPlainString() + " 元";
            } else if (item.getCalcType() != null && item.getCalcType() == FeeItem.CALC_TYPE_RATIO
                    && item.getRatio() != null) {
                amount = baseAmount.multiply(item.getRatio()).setScale(2, RoundingMode.HALF_UP);
                basis = "运费 " + baseAmount.toPlainString() + " × "
                        + item.getRatio().stripTrailingZeros().toPlainString() + " = " + amount.toPlainString();
            }
            if (amount == null) {
                continue;
            }
            RateCardPriceResult.FeeAmount fee = new RateCardPriceResult.FeeAmount();
            fee.setFeeCode(item.getFeeCode());
            fee.setFeeName(feeNames.getOrDefault(item.getFeeCode(), item.getFeeCode()));
            fee.setAmount(amount);
            fee.setCalcBasis(basis);
            fees.add(fee);
        }
        return fees;
    }

    private Map<String, String> loadFeeNames() {
        Map<String, String> names = new HashMap<>();
        List<FeeItem> items = feeItemService.list(new LambdaQueryWrapper<FeeItem>()
                .eq(FeeItem::getStatus, FeeItem.STATUS_ENABLED));
        for (FeeItem item : items) {
            names.put(item.getFeeCode(), item.getFeeName());
        }
        return names;
    }

    /** 区域匹配度：区/县精确=2，仅城市=1，不限=0 */
    private int specificity(RateCard card, String cityId, String countyId) {
        if (trimToNull(card.getReceiverCountyId()) != null) {
            return 2;
        }
        if (trimToNull(card.getReceiverCityId()) != null) {
            return 1;
        }
        return 0;
    }

    // ------------------------------------------------------------------
    // 校验
    // ------------------------------------------------------------------

    private void validateCard(RateCard card) {
        if (card == null) {
            throw new IllegalArgumentException("费率卡不能为空");
        }
        if (StringUtils.isBlank(card.getCardNo())) {
            throw new IllegalArgumentException("费率卡编号不能为空");
        }
        if (StringUtils.isBlank(card.getCardName())) {
            throw new IllegalArgumentException("费率卡名称不能为空");
        }
        if (card.getEffectiveFrom() == null) {
            throw new IllegalArgumentException("生效日期不能为空");
        }
        if (card.getEffectiveTo() != null && card.getEffectiveTo().isBefore(card.getEffectiveFrom())) {
            throw new IllegalArgumentException("失效日期不能早于生效日期");
        }
    }

    /**
     * 明细校验。requireBase=true（发布/启用）时至少一条基础运费。
     * 重量段允许首尾相接（0~1 与 1~2），不允许区间重叠；附加费要求费用项存在且已启用。
     */
    private void validateItems(List<RateCardItem> items, boolean requireBase) {
        long baseCount = items.stream()
                .filter(i -> i.getItemType() != null && i.getItemType() == RateCardItem.TYPE_BASE)
                .count();
        if (requireBase && baseCount == 0) {
            throw new IllegalArgumentException("发布前至少需要一条基础运费重量段");
        }
        List<RateCardItem> bases = new ArrayList<>();
        for (RateCardItem item : items) {
            if (item.getItemType() == null) {
                throw new IllegalArgumentException("明细类型不能为空");
            }
            if (item.getItemType() == RateCardItem.TYPE_BASE) {
                validateBaseItem(item);
                bases.add(item);
            } else if (item.getItemType() == RateCardItem.TYPE_FEE) {
                validateFeeItem(item);
            } else {
                throw new IllegalArgumentException("未知明细类型：" + item.getItemType());
            }
        }
        assertNoOverlap(bases);
    }

    private void validateBaseItem(RateCardItem item) {
        if (item.getPriceType() == null
                || (item.getPriceType() != RateCardItem.PRICE_TYPE_PER_WAYBILL
                && item.getPriceType() != RateCardItem.PRICE_TYPE_PER_TON)) {
            throw new IllegalArgumentException("基础运费的计价方式须为 1按票 或 2按吨");
        }
        if (item.getPrice() == null || item.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("基础运费单价必须大于 0");
        }
        if (item.getDiscount() == null) {
            item.setDiscount(BigDecimal.ONE);
        }
        if (item.getDiscount().compareTo(BigDecimal.ZERO) <= 0
                || item.getDiscount().compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("折扣须在 (0,1] 区间（0.90=9折，1.00=无折扣）");
        }
        BigDecimal min = item.getWeightMin() == null ? BigDecimal.ZERO : item.getWeightMin();
        BigDecimal max = item.getWeightMax();
        if (min.compareTo(BigDecimal.ZERO) < 0 || (max != null && max.compareTo(BigDecimal.ZERO) < 0)) {
            throw new IllegalArgumentException("重量段不能为负数");
        }
        if (max != null && max.compareTo(min) < 0) {
            throw new IllegalArgumentException("重量段上限不能小于下限");
        }
    }

    private void validateFeeItem(RateCardItem item) {
        if (StringUtils.isBlank(item.getFeeCode())) {
            throw new IllegalArgumentException("附加费的费用的编码不能为空");
        }
        FeeItem feeItem = feeItemService.getOne(new LambdaQueryWrapper<FeeItem>()
                .eq(FeeItem::getFeeCode, item.getFeeCode().trim())
                .eq(FeeItem::getStatus, FeeItem.STATUS_ENABLED)
                .last("LIMIT 1"));
        if (feeItem == null) {
            throw new IllegalArgumentException("费用项不存在或未启用：" + item.getFeeCode());
        }
        if (item.getCalcType() == null
                || (item.getCalcType() != FeeItem.CALC_TYPE_FIXED && item.getCalcType() != FeeItem.CALC_TYPE_RATIO)) {
            throw new IllegalArgumentException("附加费计费方式须为 1固定金额 或 2按运费比例");
        }
        if (item.getCalcType() == FeeItem.CALC_TYPE_FIXED
                && (item.getFixedAmount() == null || item.getFixedAmount().compareTo(BigDecimal.ZERO) <= 0)) {
            throw new IllegalArgumentException("固定金额必须大于 0（费用项 " + item.getFeeCode() + "）");
        }
        if (item.getCalcType() == FeeItem.CALC_TYPE_RATIO
                && (item.getRatio() == null || item.getRatio().compareTo(BigDecimal.ZERO) <= 0
                || item.getRatio().compareTo(BigDecimal.ONE) > 0)) {
            throw new IllegalArgumentException("运费比例须在 (0,1] 区间（费用项 " + item.getFeeCode() + "）");
        }
    }

    /** 重量段重叠检查：排序后下一段下限 < 当前段上限 即视为重叠（首尾相接不算） */
    private void assertNoOverlap(List<RateCardItem> bases) {
        if (bases.size() < 2) {
            return;
        }
        bases.sort(Comparator.comparing(this::minValue));
        for (int i = 1; i < bases.size(); i++) {
            BigDecimal prevMax = bases.get(i - 1).getWeightMax();
            BigDecimal curMin = minValue(bases.get(i));
            if (prevMax != null && curMin.compareTo(prevMax) < 0) {
                throw new IllegalArgumentException("重量段存在重叠，请调整后保存（重叠段："
                        + minValue(bases.get(i - 1)) + "~" + prevMax + " 与 "
                        + curMin + "~" + bases.get(i).getWeightMax() + "）");
            }
        }
    }

    private BigDecimal minValue(RateCardItem item) {
        return item.getWeightMin() == null ? BigDecimal.ZERO : item.getWeightMin();
    }

    private List<RateCardItem> normalizeItems(Long cardId, List<RateCardItem> items, Long operator) {
        LocalDateTime now = LocalDateTime.now();
        List<RateCardItem> result = new ArrayList<>();
        int seq = 0;
        for (RateCardItem item : items) {
            if (item == null || item.getItemType() == null) {
                continue;
            }
            item.setId(null);
            item.setCardId(cardId);
            item.setSeq(item.getSeq() == null ? seq : item.getSeq());
            item.setCreateBy(operator);
            item.setCreateTime(now);
            item.setUpdateBy(operator);
            item.setUpdateTime(now);
            result.add(item);
            seq++;
        }
        return result;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
