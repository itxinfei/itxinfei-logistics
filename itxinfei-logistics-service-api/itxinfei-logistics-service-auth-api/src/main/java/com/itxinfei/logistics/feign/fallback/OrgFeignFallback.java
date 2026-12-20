package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.OrgTreeDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.feign.OrgFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 组织 Feign 熔断降级
 */
@Slf4j
@Component
public class OrgFeignFallback implements OrgFeign {

    @Override
    public OrgDTO get(Long id) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.get({}), 返回null", id);
        return null;
    }

    @Override
    public Long getTenantIdByOrgId(Long orgId) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.getTenantIdByOrgId({}), 返回null", orgId);
        return null;
    }

    @Override
    public List<OrgDTO> list(Integer orgType, List<Long> ids, Long countyId, Long parentId, List<Long> parentIds) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.list, 返回空列表");
        return Collections.emptyList();
    }

    @Override
    public List<OrgTreeDTO> tree(String parentId, Boolean flag) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.tree, 返回空列表");
        return Collections.emptyList();
    }

    @Override
    public PageResponse<OrgDTO> pageLike(Integer pageSize, Integer page, String keyword,
                                         Long cityId, String latitude, String longitude) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.pageLike, 返回空分页");
        return emptyPage();
    }

    @Override
    public List<OrgDTO> listByCountyIds(Integer orgType, List<Long> countyIds) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.listByCountyIds, 返回空列表");
        return Collections.emptyList();
    }

    @Override
    public List<OrgDTO> listByVillage(Integer orgType, Long villageId) {
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.listByVillage({}, {}), 返回空列表", orgType, villageId);
        return Collections.emptyList();
    }

    @Override
    public List<Long> scopeOrgIds(Long userId) {
        // FEAT-022：降级返回 null＝「不可判定」，调用方按不加条件放行并告警（fail-open）；
        // 不返回空列表，避免 auth 抖动时把业务列表全过滤成空导致大面积不可用。
        log.warn("远程调用 itxinfei-logistics-auth 失败: OrgFeign.scopeOrgIds({}), 返回null(不做机构过滤)", userId);
        return null;
    }

    private PageResponse<OrgDTO> emptyPage() {
        return PageResponse.<OrgDTO>builder()
                .counts(0L)
                .pagesize(0)
                .pages(0L)
                .page(0)
                .items(Collections.emptyList())
                .build();
    }
}
