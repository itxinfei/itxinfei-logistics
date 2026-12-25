package com.itxinfei.logistics.service.truck;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.truck.XfTruckTypeGoodsType;

import java.util.List;

/**
 * 车辆类型-货物类型 关联 服务类
 */
public interface IPdTruckTypeGoodsTypeService extends IService<XfTruckTypeGoodsType> {

    /**
     * 添加车辆类型与货物类型关联
     */
    void saveTruckTypeGoodsType(XfTruckTypeGoodsType xfTruckTypeGoodsType);

    /**
     * 批量添加车辆类型与货物类型关联
     */
    void batchSave(List<XfTruckTypeGoodsType> truckTypeGoodsTypeList);

    /**
     * 删除关联关系
     */
    void delete(Long truckTypeId, Long goodsTypeId);

    /**
     * 获取车辆类型与货物类型关联
     */
    List<XfTruckTypeGoodsType> findAll(Long truckTypeId, Long goodsTypeId);

    /**
     * 按车辆类型ID批量查询关联（R-base-010：分页/列表避免逐行查库）
     *
     * @param truckTypeIds 车辆类型ID集合，空集合直接返回空列表
     */
    List<XfTruckTypeGoodsType> findAllByTruckTypeIds(List<Long> truckTypeIds);

    /**
     * 按货物类型ID批量查询关联（R-base-010：分页/列表避免逐行查库）
     *
     * @param goodsTypeIds 货物类型ID集合，空集合直接返回空列表
     */
    List<XfTruckTypeGoodsType> findAllByGoodsTypeIds(List<Long> goodsTypeIds);
}
