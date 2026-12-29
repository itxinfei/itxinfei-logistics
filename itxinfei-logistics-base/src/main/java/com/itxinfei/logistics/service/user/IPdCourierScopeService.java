package com.itxinfei.logistics.service.user;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.user.XfCourierScope;

import java.util.List;

/**
 * 快递员作业范围 服务类
 */
public interface IPdCourierScopeService extends IService<XfCourierScope> {

    /**
     * 批量保存快递员作业范围
     */
    void batchSave(List<XfCourierScope> scopeList);

    /**
     * 删除快递员作业范围
     *
     * @param areaId    行政区域id
     * @param courierId 快递员账号id
     */
    void delete(Integer areaId, Long courierId);

    List<XfCourierScope> findAll(Integer areaId, Long courierId);

    /**
     * 按视野范围（bbox）查询快递员作业范围（口径同机构范围 {@code findInBounds}）。
     */
    List<XfCourierScope> findInBounds(Double minLng, Double minLat, Double maxLng, Double maxLat);
}
