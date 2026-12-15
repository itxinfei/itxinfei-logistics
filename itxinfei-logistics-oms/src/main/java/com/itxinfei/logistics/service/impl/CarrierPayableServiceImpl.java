package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.CarrierPayable;
import com.itxinfei.logistics.mapper.CarrierPayableMapper;
import com.itxinfei.logistics.service.ICarrierPayableService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 承运商应付实现（《79》卡 D ①）
 *
 * <p>金额口径：POD-06 协议价费率卡尚未建，本阶段取 yml 的
 * {@code finance.carrier-payable.fixed-amount}（元/趟），并在 price_source 记 CONFIG_FIXED；
 * 费率卡落地后改为按卡计算并写 RATE_CARD，表结构不变。
 * <b>禁止在代码里写死金额</b>——数值只能来自配置。</p>
 *
 * <p>幂等：uk_tenant_tran 兜底；并发窗口撞键时回查既有行返回 null，不报错。</p>
 */
@Slf4j
@Service
public class CarrierPayableServiceImpl extends ServiceImpl<CarrierPayableMapper, CarrierPayable>
        implements ICarrierPayableService {

    @Autowired
    private CustomIdGenerator idGenerator;

    /** 过渡口径：外协承运商每趟固定应付（元）。费率卡（POD-06）建好后废弃此项 */
    @Value("${finance.carrier-payable.fixed-amount:200.00}")
    private BigDecimal fixedAmount;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CarrierPayable generate(Long tranOrderId, Long carrierId, Long truckId, Long operatorId) {
        if (tranOrderId == null || carrierId == null) {
            log.warn("[承运商应付] 参数不全，跳过生成: tranOrderId={}, carrierId={}", tranOrderId, carrierId);
            return null;
        }
        CarrierPayable existed = lambdaQuery()
                .eq(CarrierPayable::getTranOrderId, tranOrderId)
                .one();
        if (existed != null) {
            log.info("[承运商应付] 运输任务[{}]应付已存在，幂等跳过: payableNo={}",
                    tranOrderId, existed.getPayableNo());
            return null;
        }
        BigDecimal amount = fixedAmount == null ? BigDecimal.ZERO : fixedAmount;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            // 金额没配就不落 0 元应付：0 元单进了对账页只会制造噪音
            log.warn("[承运商应付] finance.carrier-payable.fixed-amount 未配置或为 0，运输任务[{}]不生成应付",
                    tranOrderId);
            return null;
        }

        Long id = idGenerator.nextId(new CarrierPayable());
        LocalDateTime now = LocalDateTime.now();
        CarrierPayable payable = new CarrierPayable();
        payable.setId(id);
        payable.setPayableNo("CP" + id);
        payable.setTranOrderId(tranOrderId);
        payable.setCarrierId(carrierId);
        payable.setTruckId(truckId);
        payable.setAmount(amount);
        payable.setPriceSource(CarrierPayable.PRICE_SOURCE_CONFIG_FIXED);
        payable.setStatus(CarrierPayable.STATUS_PENDING);
        payable.setCreateBy(operatorId);
        payable.setCreateTime(now);
        payable.setUpdateBy(operatorId);
        payable.setUpdateTime(now);
        try {
            baseMapper.insert(payable);
        } catch (DuplicateKeyException e) {
            log.info("[承运商应付] 运输任务[{}]应付已由并发请求生成，幂等返回", tranOrderId);
            return null;
        }
        log.info("[承运商应付] 生成成功: payableNo={}, 运输任务={}, 承运商={}, 金额={}, 口径={}",
                payable.getPayableNo(), tranOrderId, carrierId, amount, payable.getPriceSource());
        return payable;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirm(Long id, Long operatorId, String remark) {
        CarrierPayable payable = baseMapper.selectById(id);
        if (payable == null || payable.getStatus() == null || payable.getStatus() != CarrierPayable.STATUS_PENDING) {
            log.warn("[承运商应付] 确认失败：不存在或状态非待确认: id={}, status={}",
                    id, payable == null ? null : payable.getStatus());
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        CarrierPayable upd = new CarrierPayable();
        upd.setId(id);
        upd.setStatus(CarrierPayable.STATUS_CONFIRMED);
        upd.setConfirmBy(operatorId);
        upd.setConfirmTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        if (StringUtils.isNotBlank(remark)) {
            upd.setRemark(remark);
        }
        baseMapper.updateById(upd);
        log.info("[承运商应付] 确认成功: id={}, payableNo={}, 操作人={}", id, payable.getPayableNo(), operatorId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean writeOff(Long id, Long operatorId) {
        CarrierPayable payable = baseMapper.selectById(id);
        if (payable == null || payable.getStatus() == null || payable.getStatus() != CarrierPayable.STATUS_CONFIRMED) {
            log.warn("[承运商应付] 核销失败：不存在或状态非已确认: id={}, status={}",
                    id, payable == null ? null : payable.getStatus());
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        CarrierPayable upd = new CarrierPayable();
        upd.setId(id);
        upd.setStatus(CarrierPayable.STATUS_WRITTEN_OFF);
        upd.setWriteOffBy(operatorId);
        upd.setWriteOffTime(now);
        upd.setUpdateBy(operatorId);
        upd.setUpdateTime(now);
        baseMapper.updateById(upd);
        log.info("[承运商应付] 核销成功: id={}, payableNo={}, 操作人={}", id, payable.getPayableNo(), operatorId);
        return true;
    }

    @Override
    public IPage<CarrierPayable> page(Integer page, Integer pageSize, String payableNo,
                                      Long carrierId, Integer status) {
        return lambdaQuery()
                .like(StringUtils.isNotBlank(payableNo), CarrierPayable::getPayableNo, payableNo)
                .eq(carrierId != null, CarrierPayable::getCarrierId, carrierId)
                .eq(status != null, CarrierPayable::getStatus, status)
                .orderByDesc(CarrierPayable::getCreateTime)
                .page(new Page<>(PageQuery.normalizePage(page, pageSize),
                        PageQuery.normalizeSize(page, pageSize)));
    }

    @Override
    public BigDecimal sumAmount(Long carrierId, LocalDate start, LocalDate end, Integer status) {
        if (carrierId == null) {
            return BigDecimal.ZERO;
        }
        LambdaQueryWrapper<CarrierPayable> wrapper = new LambdaQueryWrapper<CarrierPayable>()
                .eq(CarrierPayable::getCarrierId, carrierId)
                .eq(status != null, CarrierPayable::getStatus, status)
                .isNull(CarrierPayable::getBillId)
                .ge(start != null, CarrierPayable::getCreateTime, start == null ? null : start.atStartOfDay())
                .lt(end != null, CarrierPayable::getCreateTime, end == null ? null : end.plusDays(1).atStartOfDay());
        return list(wrapper).stream()
                .map(p -> p.getAmount() == null ? BigDecimal.ZERO : p.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
