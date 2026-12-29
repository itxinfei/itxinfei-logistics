package com.itxinfei.logistics.feign.user;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Hidden;

import java.util.List;

@FeignClient(name = "itxinfei-logistics-base")
// 2026-10-10：Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到方法路径（URL 不变）
@Hidden
public interface CourierScopeFeign {
    /**
     * 批量保存快递员业务范围
     *
     * @param dtoList 快递员业务范围信息
     * @return 返回信息
     */
    @PostMapping("scope/courier/batch")
    Result batchSaveCourierScope(@RequestBody List<CourierScopeDto> dtoList);

    /**
     * 删除快递员业务范围信息
     *
     * @param dto 参数
     * @return 返回信息
     */
    @DeleteMapping("scope/courier")
    Result deleteCourierScope(@RequestBody CourierScopeDto dto);

    /**
     * 获取快递员业务范围列表
     *
     * @param areaId 行政区域id
     * @param userId 快递员id
     * @return 快递员业务范围列表
     */
    @GetMapping("scope/courier")
    List<CourierScopeDto> findAllCourierScope(@RequestParam(name = "areaId", required = false) String areaId, @RequestParam(name = "userId", required = false) String userId);

    /**
     * 视野内快递员围栏（bbox 粗筛；四参数全空＝全部）
     */
    @GetMapping("scope/courier/bounds")
    List<CourierScopeDto> findCourierScopeInBounds(@RequestParam(name = "minLng", required = false) Double minLng,
                                                  @RequestParam(name = "minLat", required = false) Double minLat,
                                                  @RequestParam(name = "maxLng", required = false) Double maxLng,
                                                  @RequestParam(name = "maxLat", required = false) Double maxLat);
}
