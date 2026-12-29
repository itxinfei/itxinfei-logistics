package com.itxinfei.logistics.feign.agency;

import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.agency.fallback.AgencyScopeFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Hidden;

import java.util.List;

@FeignClient(value = "itxinfei-logistics-base", fallback = AgencyScopeFeignFallback.class, path = "/scope")
@Hidden
public interface AgencyScopeFeign {
    /**
     * 批量保存机构业务范围
     *
     * @param dtoList 机构业务范围信息
     * @return 返回信息
     */
    @PostMapping("/agency/batch")
    Result batchSaveAgencyScope(@RequestBody List<AgencyScopeDto> dtoList);

    /**
     * 删除机构业务范围信息
     *
     * @param dto 参数
     * @return 返回信息
     */
    @DeleteMapping("/agency")
    Result deleteAgencyScope(@RequestBody AgencyScopeDto dto);

    /**
     * 获取机构业务范围列表
     *
     * @param areaId   行政区域id
     * @param agencyId 机构id
     * @return 机构业务范围列表
     */
    @GetMapping("/agency")
    List<AgencyScopeDto> findAllAgencyScope(@RequestParam(name = "areaId", required = false) String areaId, @RequestParam(name = "agencyId", required = false) String agencyId, @RequestParam(name = "agencyIds", required = false) List<String> agencyIds, @RequestParam(name = "areaIds", required = false) List<String> areaIds);

    /**
     * 视野内机构围栏（bbox 粗筛；四参数全空＝全部）
     */
    @GetMapping("/agency/bounds")
    List<AgencyScopeDto> findAgencyScopeInBounds(@RequestParam(name = "minLng", required = false) Double minLng,
                                                 @RequestParam(name = "minLat", required = false) Double minLat,
                                                 @RequestParam(name = "maxLng", required = false) Double maxLng,
                                                 @RequestParam(name = "maxLat", required = false) Double maxLat);
}
