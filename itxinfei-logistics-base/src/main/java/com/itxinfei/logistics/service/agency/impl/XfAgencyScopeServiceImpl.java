package com.itxinfei.logistics.service.agency.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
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
}
