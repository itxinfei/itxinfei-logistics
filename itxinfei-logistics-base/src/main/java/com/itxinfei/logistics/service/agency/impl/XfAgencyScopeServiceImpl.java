package com.itxinfei.logistics.service.agency.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.PolygonFence;
import com.itxinfei.logistics.entity.agency.XfAgencyScope;
import com.itxinfei.logistics.mapper.agency.XfAgencyScopeMapper;
import com.itxinfei.logistics.service.agency.IPdAgencyScopeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 机构作业范围 服务实现类
 */
@Slf4j
@Service
public class XfAgencyScopeServiceImpl extends ServiceImpl<XfAgencyScopeMapper, XfAgencyScope>
        implements IPdAgencyScopeService {

    /**
     * 批量保存（增量添加语义，无先删）。
     *
     * <p>R-base-008：同批/重复提交只插一次——先查本租户已存在的 (orgId, areaId) 组合并过滤；
     * 并发下两个请求同时通过检查时由 DB 唯一索引 uk_tenant_org_area 兜底，捕获后按重复提交处理，不抛给前端。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchSave(List<XfAgencyScope> scopeList) {
        if (scopeList == null || scopeList.isEmpty()) {
            return;
        }
        List<Long> orgIds = scopeList.stream().map(XfAgencyScope::getOrgId)
                .filter(Objects::nonNull).distinct().toList();
        // 只赋值一次：后面被 lambda 引用，必须 effectively final
        Set<String> existingKeys = orgIds.isEmpty()
                ? Set.of()
                : baseMapper.selectList(new LambdaQueryWrapper<XfAgencyScope>()
                                .in(XfAgencyScope::getOrgId, orgIds))
                        .stream()
                        .map(s -> scopeKey(s.getOrgId(), s.getAreaId()))
                        .collect(Collectors.toSet());
        List<XfAgencyScope> toInsert = scopeList.stream()
                .filter(s -> !existingKeys.contains(scopeKey(s.getOrgId(), s.getAreaId())))
                .toList();
        if (toInsert.isEmpty()) {
            log.info("[机构范围] 批量保存全部已存在，跳过: size={}", scopeList.size());
            return;
        }
        try {
            saveBatch(toInsert);
        } catch (DuplicateKeyException e) {
            log.warn("[机构范围] 并发插入命中唯一约束，按重复提交处理: size={}", toInsert.size());
        }
    }

    /** (orgId, areaId) 组合键，null 归一为 "null"，避免拼接歧义 */
    private static String scopeKey(Long orgId, Integer areaId) {
        return orgId + ":" + areaId;
    }

    @Override
    public void delete(Integer areaId, Long orgId) {
        LambdaQueryWrapper<XfAgencyScope> wrapper = new LambdaQueryWrapper<>();
        boolean canExecute = false;
        if (areaId != null) {
            wrapper.eq(XfAgencyScope::getAreaId, areaId);
            canExecute = true;
        }
        if (orgId != null) {
            wrapper.eq(XfAgencyScope::getOrgId, orgId);
            canExecute = true;
        }
        if (canExecute) {
            baseMapper.delete(wrapper);
        }
    }

    @Override
    public List<XfAgencyScope> findAll(Integer areaId, Long orgId, List<Long> orgIds, List<Integer> areaIds) {
        LambdaQueryWrapper<XfAgencyScope> wrapper = new LambdaQueryWrapper<>();
        if (areaId != null) {
            wrapper.eq(XfAgencyScope::getAreaId, areaId);
        }
        if (orgId != null) {
            wrapper.eq(XfAgencyScope::getOrgId, orgId);
        }
        if (orgIds != null && !orgIds.isEmpty()) {
            wrapper.in(XfAgencyScope::getOrgId, orgIds);
        }
        if (areaIds != null && !areaIds.isEmpty()) {
            wrapper.in(XfAgencyScope::getAreaId, areaIds);
        }
        return baseMapper.selectList(wrapper);
    }

    /**
     * bbox 内存过滤实现。
     *
     * <p>polygon_points 是 JSON 文本列（顶点环数组），SQL 层做不了空间运算，只能全表取出后
     * 逐条解析、用多边形外接矩形与查询框做矩形相交判定。围栏量级小（dev 实测机构 21 / 快递员 8），
     * 内存过滤成本可忽略；若后续量级上千，应加冗余 min/max 经纬度列或空间索引。</p>
     */
    @Override
    public List<XfAgencyScope> findInBounds(Double minLng, Double minLat, Double maxLng, Double maxLat) {
        List<XfAgencyScope> all = baseMapper.selectList(new LambdaQueryWrapper<>());
        // 四个边界全空＝不过滤（前端只画当前机构时也会这么调）
        if (minLng == null && minLat == null && maxLng == null && maxLat == null) {
            return all;
        }
        return all.stream()
                .filter(s -> bboxIntersects(s.getPolygonPoints(), minLng, minLat, maxLng, maxLat))
                .toList();
    }

    /**
     * 多边形外接矩形与查询框是否相交，实现见 {@link PolygonFence#bboxIntersects}。
     */
    static boolean bboxIntersects(String polygonPoints, Double minLng, Double minLat, Double maxLng, Double maxLat) {
        return PolygonFence.bboxIntersects(polygonPoints, minLng, minLat, maxLng, maxLat);
    }
}
