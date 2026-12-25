package com.itxinfei.logistics.service.truck.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.truck.XfTruckTypeGoodsType;
import com.itxinfei.logistics.mapper.truck.XfTruckTypeGoodsTypeMapper;
import com.itxinfei.logistics.service.truck.IPdTruckTypeGoodsTypeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 车辆类型-货物类型 关联 服务实现类
 */
@Slf4j
@Service
public class XfTruckTypeGoodsTypeServiceImpl extends ServiceImpl<XfTruckTypeGoodsTypeMapper, XfTruckTypeGoodsType>
        implements IPdTruckTypeGoodsTypeService {

    @Override
    public void saveTruckTypeGoodsType(XfTruckTypeGoodsType xfTruckTypeGoodsType) {
        try {
            baseMapper.insert(xfTruckTypeGoodsType);
        } catch (DuplicateKeyException e) {
            // uk_truck_goods：该车型已关联此货物类型，幂等视为成功
            log.info("车型货物关联重复写入（已存在）: truckTypeId={}, goodsTypeId={}",
                    xfTruckTypeGoodsType.getTruckTypeId(), xfTruckTypeGoodsType.getGoodsTypeId());
        }
    }

    @Override
    public void batchSave(List<XfTruckTypeGoodsType> truckTypeGoodsTypeList) {
        if (truckTypeGoodsTypeList == null || truckTypeGoodsTypeList.isEmpty()) {
            return;
        }
        // 入参去重：同一车型重复勾同一货物类型会撞 uk_truck_goods
        List<XfTruckTypeGoodsType> distinct = truckTypeGoodsTypeList.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.collectingAndThen(
                        Collectors.toMap(t -> t.getTruckTypeId() + "_" + t.getGoodsTypeId(), t -> t, (a, b) -> a),
                        m -> new ArrayList<>(m.values())));
        try {
            saveBatch(distinct);
        } catch (DuplicateKeyException e) {
            // 上层是「先删后插」：并发保存同一对象时输的一方撞唯一键，此时关联已由对方写入，幂等视为成功
            log.info("车型货物关联并发写入触发唯一键（对方已写入），本次忽略: size={}", distinct.size());
        }
    }

    @Override
    public void delete(Long truckTypeId, Long goodsTypeId) {
        LambdaQueryWrapper<XfTruckTypeGoodsType> wrapper = new LambdaQueryWrapper<>();
        boolean canExecute = false;
        if (truckTypeId != null) {
            wrapper.eq(XfTruckTypeGoodsType::getTruckTypeId, truckTypeId);
            canExecute = true;
        }
        if (goodsTypeId != null) {
            wrapper.eq(XfTruckTypeGoodsType::getGoodsTypeId, goodsTypeId);
            canExecute = true;
        }
        if (canExecute) {
            baseMapper.delete(wrapper);
        }
    }

    @Override
    public List<XfTruckTypeGoodsType> findAll(Long truckTypeId, Long goodsTypeId) {
        LambdaQueryWrapper<XfTruckTypeGoodsType> wrapper = new LambdaQueryWrapper<>();
        if (truckTypeId != null) {
            wrapper.eq(XfTruckTypeGoodsType::getTruckTypeId, truckTypeId);
        }
        if (goodsTypeId != null) {
            wrapper.eq(XfTruckTypeGoodsType::getGoodsTypeId, goodsTypeId);
        }
        return baseMapper.selectList(wrapper);
    }

    @Override
    public List<XfTruckTypeGoodsType> findAllByTruckTypeIds(List<Long> truckTypeIds) {
        if (truckTypeIds == null || truckTypeIds.isEmpty()) {
            return new ArrayList<>();
        }
        return baseMapper.selectList(new LambdaQueryWrapper<XfTruckTypeGoodsType>()
                .in(XfTruckTypeGoodsType::getTruckTypeId, truckTypeIds));
    }

    @Override
    public List<XfTruckTypeGoodsType> findAllByGoodsTypeIds(List<Long> goodsTypeIds) {
        if (goodsTypeIds == null || goodsTypeIds.isEmpty()) {
            return new ArrayList<>();
        }
        return baseMapper.selectList(new LambdaQueryWrapper<XfTruckTypeGoodsType>()
                .in(XfTruckTypeGoodsType::getGoodsTypeId, goodsTypeIds));
    }
}
