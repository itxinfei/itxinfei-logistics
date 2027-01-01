package com.itxinfei.logistics.controller.scope;

import com.google.gson.Gson;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.ObjectUtils;
import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.agency.XfAgencyScope;
import com.itxinfei.logistics.entity.user.XfCourierScope;
import com.itxinfei.logistics.service.agency.IPdAgencyScopeService;
import com.itxinfei.logistics.service.user.IPdCourierScopeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/**
 * <p>
 * 业务范围表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-23
 */
@RestController
@RequestMapping("scope")
@Slf4j
public class ScopeController {
    @Autowired
    private IPdAgencyScopeService agencyScopService;
    @Autowired
    private IPdCourierScopeService courierScopeService;

    private static final Gson GSON = new Gson();

    /**
     * 批量保存机构业务范围
     *
     * @param dtoList 机构业务范围信息
     * @return 返回信息
     */
    @PostMapping("/agency/batch")
    public Result batchSaveAgencyScope(@RequestBody List<AgencyScopeDto> dtoList) {
        agencyScopService.batchSave(dtoList.stream().map(dto -> {
            XfAgencyScope scope = new XfAgencyScope();
            BeanUtils.copyProperties(dto, scope);
            scope.setOrgId(IdConverter.toLong(dto.getAgencyId()));
            scope.setAreaId(IdConverter.toInteger(dto.getAreaId()));
            if (!ObjectUtils.isEmpty(dto.getMutiPoints())) {
                scope.setPolygonPoints(JSON.toJSONString(dto.getMutiPoints()));
            }
            return scope;
        }).toList());
        return Result.ok();
    }

    /**
     * 删除机构业务范围信息
     *
     * @param dto 参数
     * @return 返回信息
     */
    @DeleteMapping("/agency")
    public Result deleteAgencyScope(@RequestBody AgencyScopeDto dto) {
        agencyScopService.delete(IdConverter.toInteger(dto.getAreaId()), IdConverter.toLong(dto.getAgencyId()));
        return Result.ok();
    }

    /**
     * 获取机构业务范围列表
     *
     * @param areaId   行政区域id
     * @param agencyId 机构id
     * @return 机构业务范围列表
     */
    @GetMapping("/agency")
    public List<AgencyScopeDto> findAllAgencyScope(@RequestParam(name = "areaId", required = false) String areaId,
                                                   @RequestParam(name = "agencyId", required = false) String agencyId,
                                                   @RequestParam(name = "agencyIds", required = false) List<String> agencyIds,
                                                   @RequestParam(name = "areaIds", required = false) List<String> areaIds) {
        return agencyScopService.findAll(IdConverter.toInteger(areaId), IdConverter.toLong(agencyId),
                IdConverter.toLongList(agencyIds), IdConverter.toIntegerList(areaIds)).stream()
                .map(this::toAgencyScopeDto).toList();
    }

    /**
     * 视野内机构围栏（bbox 粗筛，电子围栏可视化用）。
     *
     * <p>四个边界全空＝返回全部；任一非空即按多边形外接矩形与查询框相交过滤。
     * 坐标入参为 WGS84（与库内一致），前端渲染前自行转 BD09。</p>
     */
    @GetMapping("/agency/bounds")
    public List<AgencyScopeDto> findAgencyScopeInBounds(
            @RequestParam(name = "minLng", required = false) Double minLng,
            @RequestParam(name = "minLat", required = false) Double minLat,
            @RequestParam(name = "maxLng", required = false) Double maxLng,
            @RequestParam(name = "maxLat", required = false) Double maxLat) {
        return agencyScopService.findInBounds(minLng, minLat, maxLng, maxLat).stream()
                .map(this::toAgencyScopeDto).toList();
    }

    /** 实体 → DTO（两个查询端点共用，避免字段映射漂移） */
    private AgencyScopeDto toAgencyScopeDto(XfAgencyScope scope) {
        AgencyScopeDto dto = new AgencyScopeDto();
        BeanUtils.copyProperties(scope, dto);
        dto.setId(IdConverter.toStr(scope.getId()));
        dto.setAgencyId(IdConverter.toStr(scope.getOrgId()));
        dto.setAreaId(scope.getAreaId() == null ? null : scope.getAreaId().toString());
        if (StringUtils.isNotBlank(scope.getPolygonPoints())) {
            dto.setMutiPoints(parsePolygon(scope.getPolygonPoints()));
        }
        return dto;
    }

    /**
     * 解析多边形坐标 JSON；历史脏数据/畸形 JSON 按空多边形降级，不再直接抛异常给全局兜底成 500（R-base-006）
     */
    private List<List<Map>> parsePolygon(String polygonPoints) {
        try {
            return GSON.fromJson(polygonPoints, List.class);
        } catch (Exception e) {
            log.warn("[业务范围] 多边形坐标 JSON 非法，按空处理: {}", polygonPoints);
            return null;
        }
    }

    /**
     * 批量保存快递员业务范围
     *
     * @param dtoList 快递员业务范围信息
     * @return 返回信息
     */
    @PostMapping("/courier/batch")
    public Result batchSaveCourierScope(@RequestBody List<CourierScopeDto> dtoList) {
        courierScopeService.batchSave(dtoList.stream().map(dto -> {
            XfCourierScope scope = new XfCourierScope();
            BeanUtils.copyProperties(dto, scope);
            scope.setCourierId(IdConverter.toLong(dto.getUserId()));
            scope.setAreaId(IdConverter.toInteger(dto.getAreaId()));
            if (!ObjectUtils.isEmpty(dto.getMutiPoints())) {
                scope.setPolygonPoints(JSON.toJSONString(dto.getMutiPoints()));
            }
            return scope;
        }).toList());
        return Result.ok();
    }

    /**
     * 删除快递员业务范围信息
     *
     * @param dto 参数
     * @return 返回信息
     */
    @DeleteMapping("/courier")
    public Result deleteCourierScope(@RequestBody CourierScopeDto dto) {
        courierScopeService.delete(IdConverter.toInteger(dto.getAreaId()), IdConverter.toLong(dto.getUserId()));
        return Result.ok();
    }

    /**
     * 获取快递员业务范围列表
     *
     * @param areaId 行政区域id
     * @param userId 快递员id
     * @return 快递员业务范围列表
     */
    @GetMapping("/courier")
    public List<CourierScopeDto> findAllCourierScope(@RequestParam(name = "areaId", required = false) String areaId,
                                                     @RequestParam(name = "userId", required = false) String userId) {
        return courierScopeService.findAll(IdConverter.toInteger(areaId), IdConverter.toLong(userId)).stream()
                .map(this::toCourierScopeDto).toList();
    }

    /** 视野内快递员围栏（口径同机构围栏 bounds） */
    @GetMapping("/courier/bounds")
    public List<CourierScopeDto> findCourierScopeInBounds(
            @RequestParam(name = "minLng", required = false) Double minLng,
            @RequestParam(name = "minLat", required = false) Double minLat,
            @RequestParam(name = "maxLng", required = false) Double maxLng,
            @RequestParam(name = "maxLat", required = false) Double maxLat) {
        return courierScopeService.findInBounds(minLng, minLat, maxLng, maxLat).stream()
                .map(this::toCourierScopeDto).toList();
    }

    private CourierScopeDto toCourierScopeDto(XfCourierScope scope) {
        CourierScopeDto dto = new CourierScopeDto();
        BeanUtils.copyProperties(scope, dto);
        dto.setId(IdConverter.toStr(scope.getId()));
        dto.setUserId(IdConverter.toStr(scope.getCourierId()));
        dto.setAreaId(scope.getAreaId() == null ? null : scope.getAreaId().toString());
        if (StringUtils.isNotBlank(scope.getPolygonPoints())) {
            dto.setMutiPoints(parsePolygon(scope.getPolygonPoints()));
        }
        return dto;
    }
}
