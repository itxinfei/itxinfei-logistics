package com.itxinfei.logistics.service.agency;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.agency.XfAgencyScope;

import java.util.List;

/**
 * 机构作业范围 服务类
 */
public interface IPdAgencyScopeService extends IService<XfAgencyScope> {

    /**
     * 批量保存机构作业范围
     */
    void batchSave(List<XfAgencyScope> scopeList);

    /**
     * 删除机构作业范围
     *
     * @param areaId 行政区域id
     * @param orgId  机构id
     */
    void delete(Integer areaId, Long orgId);

    List<XfAgencyScope> findAll(Integer areaId, Long orgId, List<Long> orgIds, List<Integer> areaIds);

    /**
     * 按视野范围（bbox）查询机构作业范围。
     *
     * <p>四个边界全为空＝不过滤（返回全部）；任一非空即要求多边形外接矩形与查询框相交。
     * bbox 只能内存过滤：{@code polygon_points} 是 JSON 文本列，SQL 层无法做空间运算。</p>
     *
     * @param minLng 最小经度（可空）
     * @param minLat 最小纬度（可空）
     * @param maxLng 最大经度（可空）
     * @param maxLat 最大纬度（可空）
     */
    List<XfAgencyScope> findInBounds(Double minLng, Double minLat, Double maxLng, Double maxLat);
}
