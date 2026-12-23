package com.itxinfei.logistics.service.carrier.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import com.itxinfei.logistics.entity.carrier.XfCarrierTruck;
import com.itxinfei.logistics.mapper.carrier.XfCarrierTruckMapper;
import com.itxinfei.logistics.service.carrier.IPdCarrierService;
import com.itxinfei.logistics.service.carrier.IPdCarrierTruckService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 外协车辆服务实现（DSP-2 第一期）
 */
@Slf4j
@Service
public class XfCarrierTruckServiceImpl extends ServiceImpl<XfCarrierTruckMapper, XfCarrierTruck>
        implements IPdCarrierTruckService {

    @Autowired
    @Lazy
    private IPdCarrierService carrierService;

    @Override
    public XfCarrierTruck saveTruck(XfCarrierTruck truck, Long operator) {
        if (truck.getCarrierId() == null) {
            throw new IllegalArgumentException("承运商ID不能为空（外协车辆必须挂靠承运商）");
        }
        if (StringUtils.isBlank(truck.getLicensePlate())) {
            throw new IllegalArgumentException("车牌号不能为空");
        }
        XfCarrier carrier = carrierService.getById(truck.getCarrierId());
        if (carrier == null) {
            throw new IllegalArgumentException("承运商不存在：" + truck.getCarrierId());
        }
        if (carrier.getStatus() == XfCarrier.STATUS_BLACKLIST) {
            throw new IllegalArgumentException("黑名单承运商禁止挂靠车辆");
        }
        LocalDateTime now = LocalDateTime.now();
        if (truck.getId() == null) {
            // 同一车牌在全租户只允许挂靠一家承运商（uk_tenant_plate 兜底并发）
            Long dup = lambdaQuery()
                    .eq(XfCarrierTruck::getLicensePlate, truck.getLicensePlate())
                    .count();
            if (dup != null && dup > 0) {
                throw new IllegalArgumentException("车牌号已挂靠其他承运商：" + truck.getLicensePlate());
            }
            truck.setStatus(truck.getStatus() == null ? XfCarrierTruck.STATUS_NORMAL : truck.getStatus());
            truck.setCreateBy(operator);
            truck.setCreateTime(now);
            try {
                save(truck);
            } catch (DuplicateKeyException e) {
                // 并发建档被唯一键拦截，转成业务提示而不是 500
                log.info("外协车辆并发建档触发唯一键: licensePlate={}", truck.getLicensePlate());
                throw new IllegalArgumentException("车牌号已挂靠其他承运商：" + truck.getLicensePlate());
            }
        } else {
            XfCarrierTruck exists = getById(truck.getId());
            if (exists == null) {
                throw new IllegalArgumentException("外协车辆不存在：" + truck.getId());
            }
            truck.setUpdateBy(operator);
            truck.setUpdateTime(now);
            try {
                updateById(truck);
            } catch (DuplicateKeyException e) {
                log.info("外协车辆改车牌触发唯一键: id={}, licensePlate={}", truck.getId(), truck.getLicensePlate());
                throw new IllegalArgumentException("车牌号已挂靠其他承运商：" + truck.getLicensePlate());
            }
        }
        return truck;
    }

    @Override
    public List<XfCarrierTruck> listByCarrierId(Long carrierId) {
        return lambdaQuery()
                .eq(XfCarrierTruck::getCarrierId, carrierId)
                .orderByDesc(XfCarrierTruck::getCreateTime)
                .list();
    }

    @Override
    public Long findCarrierIdByPlate(String licensePlate) {
        if (StringUtils.isBlank(licensePlate)) {
            return null;
        }
        // 同一车牌只应挂靠一家承运商；出现多条按最新一条为准并告警，便于事后清理脏数据
        List<XfCarrierTruck> hits = lambdaQuery()
                .eq(XfCarrierTruck::getLicensePlate, licensePlate.trim())
                .orderByDesc(XfCarrierTruck::getCreateTime)
                .list();
        if (hits == null || hits.isEmpty()) {
            return null;
        }
        if (hits.size() > 1) {
            log.warn("外协车辆[{}]挂靠了 {} 家承运商，应付归集取最新一条: carrierId={}",
                    licensePlate, hits.size(), hits.get(0).getCarrierId());
        }
        return hits.get(0).getCarrierId();
    }
}
