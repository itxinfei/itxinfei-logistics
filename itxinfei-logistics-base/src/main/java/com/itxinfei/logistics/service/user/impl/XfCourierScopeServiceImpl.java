package com.itxinfei.logistics.service.user.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.PolygonFence;
import com.itxinfei.logistics.entity.user.XfCourierScope;
import com.itxinfei.logistics.mapper.user.XfCourierScopeMapper;
import com.itxinfei.logistics.service.user.IPdCourierScopeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 快递员作业范围 服务实现类
 */
@Slf4j
@Service
public class XfCourierScopeServiceImpl extends ServiceImpl<XfCourierScopeMapper, XfCourierScope>
        implements IPdCourierScopeService {

    /**
     * 批量保存（增量添加语义，无先删）。
     *
     * <p>R-base-008：同批/重复提交只插一次——先查本租户已存在的 (courierId, areaId) 组合并过滤；
     * 并发下两个请求同时通过检查时由 DB 唯一索引 uk_tenant_courier_area 兜底，捕获后按重复提交处理，不抛给前端。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchSave(List<XfCourierScope> scopeList) {
        if (scopeList == null || scopeList.isEmpty()) {
            return;
        }
        List<Long> courierIds = scopeList.stream().map(XfCourierScope::getCourierId)
                .filter(Objects::nonNull).distinct().toList();
        // 只赋值一次：后面被 lambda 引用，必须 effectively final
        Set<String> existingKeys = courierIds.isEmpty()
                ? Set.of()
                : baseMapper.selectList(new LambdaQueryWrapper<XfCourierScope>()
                                .in(XfCourierScope::getCourierId, courierIds))
                        .stream()
                        .map(s -> scopeKey(s.getCourierId(), s.getAreaId()))
                        .collect(Collectors.toSet());
        List<XfCourierScope> toInsert = scopeList.stream()
                .filter(s -> !existingKeys.contains(scopeKey(s.getCourierId(), s.getAreaId())))
                .toList();
        if (toInsert.isEmpty()) {
            log.info("[快递员范围] 批量保存全部已存在，跳过: size={}", scopeList.size());
            return;
        }
        try {
            saveBatch(toInsert);
        } catch (DuplicateKeyException e) {
            log.warn("[快递员范围] 并发插入命中唯一约束，按重复提交处理: size={}", toInsert.size());
        }
    }

    /** (courierId, areaId) 组合键，null 归一为 "null"，避免拼接歧义 */
    private static String scopeKey(Long courierId, Integer areaId) {
        return courierId + ":" + areaId;
    }

    @Override
    public void delete(Integer areaId, Long courierId) {
        LambdaQueryWrapper<XfCourierScope> wrapper = new LambdaQueryWrapper<>();
        boolean canExecute = false;
        if (areaId != null) {
            wrapper.eq(XfCourierScope::getAreaId, areaId);
            canExecute = true;
        }
        if (courierId != null) {
            wrapper.eq(XfCourierScope::getCourierId, courierId);
            canExecute = true;
        }
        if (canExecute) {
            baseMapper.delete(wrapper);
        }
    }

    @Override
    public List<XfCourierScope> findAll(Integer areaId, Long courierId) {
        LambdaQueryWrapper<XfCourierScope> wrapper = new LambdaQueryWrapper<>();
        if (areaId != null) {
            wrapper.eq(XfCourierScope::getAreaId, areaId);
        }
        if (courierId != null) {
            wrapper.eq(XfCourierScope::getCourierId, courierId);
        }
        return baseMapper.selectList(wrapper);
    }

    /** bbox 内存过滤，口径同机构范围（见 {@link PolygonFence#bboxIntersects}） */
    @Override
    public List<XfCourierScope> findInBounds(Double minLng, Double minLat, Double maxLng, Double maxLat) {
        List<XfCourierScope> all = baseMapper.selectList(new LambdaQueryWrapper<>());
        if (minLng == null && minLat == null && maxLng == null && maxLat == null) {
            return all;
        }
        return all.stream()
                .filter(s -> PolygonFence.bboxIntersects(s.getPolygonPoints(), minLng, minLat, maxLng, maxLat))
                .toList();
    }
}
