package com.itxinfei.logistics.service.carrier.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.carrier.XfCarrierDriver;
import com.itxinfei.logistics.mapper.carrier.XfCarrierDriverMapper;
import com.itxinfei.logistics.service.carrier.IPdCarrierDriverService;
import com.itxinfei.logistics.service.carrier.IPdCarrierService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 外协司机服务实现（DSP-2 第一期）
 */
@Slf4j
@Service
public class XfCarrierDriverServiceImpl extends ServiceImpl<XfCarrierDriverMapper, XfCarrierDriver>
        implements IPdCarrierDriverService {

    @Autowired
    @Lazy
    private IPdCarrierService carrierService;

    @Override
    public XfCarrierDriver saveDriver(XfCarrierDriver driver, Long operator) {
        if (driver.getCarrierId() == null) {
            throw new IllegalArgumentException("承运商ID不能为空（外协司机必须挂靠承运商）");
        }
        if (StringUtils.isBlank(driver.getName())) {
            throw new IllegalArgumentException("司机姓名不能为空");
        }
        XfCarrier carrier = carrierService.getById(driver.getCarrierId());
        if (carrier == null) {
            throw new IllegalArgumentException("承运商不存在：" + driver.getCarrierId());
        }
        if (carrier.getStatus() == XfCarrier.STATUS_BLACKLIST) {
            throw new IllegalArgumentException("黑名单承运商禁止挂靠司机");
        }
        LocalDateTime now = LocalDateTime.now();
        if (driver.getId() == null) {
            // 同承运商同手机号唯一（uk_tenant_carrier_phone 兜底并发）
            Long dup = lambdaQuery()
                    .eq(XfCarrierDriver::getCarrierId, driver.getCarrierId())
                    .eq(XfCarrierDriver::getPhone, driver.getPhone())
                    .count();
            if (dup != null && dup > 0) {
                throw new IllegalArgumentException("该承运商下司机手机号已存在：" + driver.getPhone());
            }
            driver.setStatus(driver.getStatus() == null ? XfCarrierDriver.STATUS_NORMAL : driver.getStatus());
            driver.setCreateBy(operator);
            driver.setCreateTime(now);
            try {
                save(driver);
            } catch (DuplicateKeyException e) {
                // 并发建档被唯一键拦截，转成业务提示而不是 500
                log.info("外协司机并发建档触发唯一键: carrierId={}, phone={}", driver.getCarrierId(), SensitiveMasker.maskMobile(driver.getPhone()));
                throw new IllegalArgumentException("该承运商下司机手机号已存在：" + driver.getPhone());
            }
        } else {
            XfCarrierDriver exists = getById(driver.getId());
            if (exists == null) {
                throw new IllegalArgumentException("外协司机不存在：" + driver.getId());
            }
            driver.setUpdateBy(operator);
            driver.setUpdateTime(now);
            try {
                updateById(driver);
            } catch (DuplicateKeyException e) {
                log.info("外协司机改手机号触发唯一键: id={}, phone={}", driver.getId(), SensitiveMasker.maskMobile(driver.getPhone()));
                throw new IllegalArgumentException("该承运商下司机手机号已存在：" + driver.getPhone());
            }
        }
        return driver;
    }

    @Override
    public List<XfCarrierDriver> listByCarrierId(Long carrierId) {
        return lambdaQuery()
                .eq(XfCarrierDriver::getCarrierId, carrierId)
                .orderByDesc(XfCarrierDriver::getCreateTime)
                .list();
    }
}
