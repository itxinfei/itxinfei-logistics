package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.Constant;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.feign.user.CourierScopeFeign;
import com.itxinfei.logistics.future.ManagerXfCompletableFuture;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.base.AreaSimpleVo;
import com.itxinfei.logistics.vo.base.angency.AgencyScopeVo;
import com.itxinfei.logistics.vo.base.businessHall.CourierScopeVo;
import com.itxinfei.logistics.vo.base.businessHall.GoodsTypeVo;
import com.itxinfei.logistics.vo.base.transforCenter.business.TruckTypeVo;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 网点管理
 */
@RestController
@RequestMapping("business-hall")
@Tag(name = "网点管理")
@Slf4j
public class BusinessHallController {
    // 地理服务客户端（批3 收敛，替代 EntCoordSyncJob 静态 HTTP 调用）
    @Autowired
    private GeoClient geoClient;
    @Autowired
    private GoodsTypeFeign goodsTypeFeign;
    @Autowired
    private TruckTypeFeign truckTypeFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private CourierScopeFeign courierScopeFeign;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private AgencyScopeFeign agencyScopeFeign;
    @Autowired
    private UserFeign userFeign;

    @Operation(summary = "添加货物类型")
    @PostMapping("/goodsType")
    @SaCheckPermission("goods-type:create")
    public GoodsTypeVo saveGoodsType(@RequestBody GoodsTypeVo vo) {
        GoodsTypeDto dto = new GoodsTypeDto();
        BeanUtils.copyProperties(vo, dto);
        //处理车辆类型关联数据
        if (vo.getTruckTypes() != null) {
            dto.setTruckTypeIds(vo.getTruckTypes().stream().map(truckTypeVo -> truckTypeVo.getId()).collect(Collectors.toList()));
        }
        GoodsTypeDto resultDto = goodsTypeFeign.saveGoodsType(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新货物类型")
    @PutMapping("/goodsType/{id}")
    @SaCheckPermission("goods-type:update")
    public GoodsTypeVo updateGoodsType(@PathVariable(name = "id") String id, @RequestBody GoodsTypeVo vo) {
        vo.setId(id);
        GoodsTypeDto dto = new GoodsTypeDto();
        BeanUtils.copyProperties(vo, dto);
        //处理车辆类型关联数据
        if (vo.getTruckTypes() != null) {
            dto.setTruckTypeIds(vo.getTruckTypes().stream().map(truckTypeVo -> truckTypeVo.getId()).collect(Collectors.toList()));
        }
        GoodsTypeDto resultDto = goodsTypeFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取货物类型分页数据")
    @GetMapping("/goodsType/page")
    @SaCheckPermission("goods-type:list")
    public PageResponse<GoodsTypeVo> findGoodsTypeByPage(@RequestParam(name = "page") Integer page,
                                                         @RequestParam(name = "pageSize") Integer pageSize,
                                                         @RequestParam(name = "name", required = false) String name,
                                                         @RequestParam(name = "truckTypeId", required = false) String truckTypeId,
                                                         @RequestParam(name = "truckTypeName", required = false) String truckTypeName) {
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        // 营业厅下单仅允许选择启用状态的货物类型（档案页放开 status 过滤后，此处显式锁定）
        PageResponse<GoodsTypeDto> goodsTypePage = goodsTypeFeign.findByPage(page, pageSize, name, truckTypeId, truckTypeName, Constant.DATA_DEFAULT_STATUS);
        //加工数据
        List<GoodsTypeDto> goodsTypeDtoList = ManagerRx.items(goodsTypePage);
        Set<String> truckTypeSet = new HashSet<>();
        goodsTypeDtoList.forEach(goodsTypeDto -> {
            if (goodsTypeDto.getTruckTypeIds() != null) {
                truckTypeSet.addAll(goodsTypeDto.getTruckTypeIds());
            }
        });
        CompletableFuture<Map> truckTypeFuture = ManagerXfCompletableFuture.truckTypeMapFuture(truckTypeFeign, truckTypeSet);
        CompletableFuture.allOf(truckTypeFuture).join();
        List<GoodsTypeVo> goodsTypeVoList = goodsTypeDtoList.stream().map(goodsTypeDto -> {
            GoodsTypeVo vo = new GoodsTypeVo();
            BeanUtils.copyProperties(goodsTypeDto, vo);
            try {
                if (goodsTypeDto.getTruckTypeIds() != null) {
                    List<TruckTypeVo> truckTypeVoList = new ArrayList<>();
                    for (String typeId : goodsTypeDto.getTruckTypeIds()) {
                        truckTypeVoList.add((TruckTypeVo) truckTypeFuture.get().get(typeId));
                    }
                    vo.setTruckTypes(truckTypeVoList);
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
            return vo;
        }).collect(Collectors.toList());
        return PageResponse.<GoodsTypeVo>builder().items(goodsTypeVoList).pagesize(pageSize).page(page)
                .counts(goodsTypePage != null ? goodsTypePage.getCounts() : 0L)
                .pages(goodsTypePage != null ? goodsTypePage.getPages() : 0L).build();
    }

    @Operation(summary = "获取货物类型详情")
    @GetMapping("/goodsType/{id}")
    @SaCheckPermission("goods-type:detail")
    public GoodsTypeVo findGoodsTypeById(@PathVariable(name = "id") String id) {
        GoodsTypeDto dto = goodsTypeFeign.fineById(id);
        GoodsTypeVo vo = new GoodsTypeVo();
        BeanUtils.copyProperties(dto, vo);
        if (dto.getTruckTypeIds() != null && dto.getTruckTypeIds().size() > 0) {
            CompletableFuture<List<TruckTypeDto>> truckTypeFuture = ManagerXfCompletableFuture.truckTypeListFuture(truckTypeFeign, dto.getTruckTypeIds());
            CompletableFuture.allOf(truckTypeFuture);
            try {
                vo.setTruckTypes(truckTypeFuture.get().stream().map(truckTypeDto -> {
                    TruckTypeVo truckTypeVo = new TruckTypeVo();
                    BeanUtils.copyProperties(truckTypeDto, truckTypeVo);
                    return truckTypeVo;
                }).collect(Collectors.toList()));
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
        }
        return vo;
    }

    @Operation(summary = "删除货物类型")
    @DeleteMapping("/goodsType/{id}")
    @SaCheckPermission("goods-type:delete")
    public Result deleteGoodsType(@PathVariable(name = "id") String id) {
        // 说明：货物类型关联校验（已被车辆类型关联时禁止删除）已在 itxinfei-logistics-base disable 侧实现
        goodsTypeFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "获取快递员分页数据")
    @GetMapping("/courier/page")
    @SaCheckPermission("courier:list")
    public PageResponse<SysUserVo> findCourierByPage(@RequestParam(name = "page") Integer page,
                                                     @RequestParam(name = "pageSize") Integer pageSize,
                                                     @RequestParam(name = "name", required = false) String name,
                                                     @RequestParam(name = "mobile", required = false) String mobile) {
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        PageResponse<UserDTO> userPage = userFeign.page(page.longValue(), pageSize.longValue(), null, StaticStation.COURIER_ID, name, null, mobile);
        if (userPage != null) {
            //处理对象转换
            List<SysUserVo> voList = ManagerRx.items(userPage).stream().map(user -> ManagerBeanUtil.parseUser2Vo(user, null, orgFeign)).collect(Collectors.toList());
            return PageResponse.<SysUserVo>builder().items(voList).page(page).pagesize(pageSize).counts(userPage.getCounts()).pages(userPage.getPages()).build();
        }
        return PageResponse.<SysUserVo>builder().items(new ArrayList<>()).page(page).pagesize(pageSize).counts(0L).pages(0L).build();
    }

    @Operation(summary = "获取快递员详情")
    @GetMapping("/courier/{id}")
    @SaCheckPermission("courier:detail")
    public SysUserVo findCourierById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long userId = IdUtils.parseOrNull(id);
        if (userId == null) {
            throw new XfException("快递员ID不合法", 400);
        }
        // 远程调用直接返回 UserDTO，可能为 null，判空避免 NPE
        UserDTO user = userFeign.get(userId);
        SysUserVo vo = null;
        if (user != null) {
            vo = ManagerBeanUtil.parseUser2Vo(user, null, orgFeign);
        }
        return vo;
    }

    @Operation(summary = "保存快递员业务范围")
    @PostMapping("/courier/scope")
    @SaCheckPermission("courier:update")
    public Result saveCourierScope(@RequestBody CourierScopeVo vo) {
        //验证和处理范围和区域信息（空数组＝清空该快递员范围，符合全量覆盖口径）
        Result result = validateParam(vo);
        if (!"0".equals(result.get("code").toString())) {
            return result;
        }
        String userId = vo.getCourier().getUserId();
        // 先取旧范围：删除后若保存失败则回滚，避免「旧的删了、新的没存上」
        List<CourierScopeDto> oldList = courierScopeFeign.findAllCourierScope(null, userId);
        try {
            //保存前先清理一遍
            CourierScopeDto deleteDto = new CourierScopeDto();
            deleteDto.setUserId(userId);
            courierScopeFeign.deleteCourierScope(deleteDto);
            //保存数据
            List<CourierScopeDto> saveList = vo.getAreas().stream().map(areaVo -> {
                CourierScopeDto dto = new CourierScopeDto();
                dto.setAreaId(areaVo.getId());
                dto.setUserId(userId);
                dto.setMutiPoints(areaVo.getMutiPoints());
                return dto;
            }).collect(Collectors.toList());
            if (!saveList.isEmpty()) {
                courierScopeFeign.batchSaveCourierScope(saveList);
            }
        } catch (Exception e) {
            // 回滚旧范围（best-effort）
            if (oldList != null && !oldList.isEmpty()) {
                try {
                    courierScopeFeign.batchSaveCourierScope(oldList);
                } catch (Exception ignored) {
                    // 回滚失败不掩盖原始错误
                }
            }
            return Result.error(5000, "范围保存失败，请稍后重试");
        }
        return Result.ok();
    }

    /**
     * 验证范围参数设置区域id
     *
     * @param vo
     * @return
     */
    private Result validateParam(CourierScopeVo vo) {
        List<AreaSimpleVo> areas = vo.getAreas();
        if (areas == null) {
            return Result.error(5000, "范围信息为空");
        }
        // 空数组＝清空，放行由保存分支只执行删除
        for (AreaSimpleVo areaSimpleVo : areas) {
            Result filled = fillOneArea(areaSimpleVo, "一个快递员作业范围必须在一个区域内");
            if (!"0".equals(filled.get("code").toString())) {
                return filled;
            }
        }
        return Result.ok();
    }

    /**
     * 逆地理回填单个区域的 id/name；任一步失败即返回错误，禁止空区域落库
     */
    private Result fillOneArea(AreaSimpleVo areaSimpleVo, String crossAreaMsg) {
        //一个区域的多个范围
        List<List<Map>> list = areaSimpleVo.getMutiPoints();
        if (list == null || list.size() == 0) {
            return Result.error(5000, "范围信息为空");
        }
        AreaDTO area = null;
        String adcodeOld = "";
        for (List<Map> listMap : list) {
            for (int i = 0; i < listMap.size(); i++) {
                Map pointMap = listMap.get(i);
                String point = getPoint(pointMap);
                // 远程调用可能返回 null，直接判空，避免 NPE
                Map map = geoClient.reverseGeocode(point);
                if (map == null) {
                    return Result.error(5000, "地图服务返回为空，请稍后重试");
                }
                Object adcodeObj = map.get("adcode");
                String adcode = adcodeObj == null ? "" : adcodeObj.toString();
                if (StringUtils.isBlank(adcode)) {
                    return Result.error(5000, "根据地图获取区划编码为空");
                }
                if (i > 0 && !Strings.CS.equals(adcode, adcodeOld)) {
                    return Result.error(5000, crossAreaMsg);
                }
                // 远程调用直接返回 AreaDTO，可能为 null，判空避免脏数据落库
                AreaDTO areaByCode = areaFeign.getByCode(adcode + "000000");
                if (areaByCode == null) {
                    return Result.error(5000, "根据区划编码未找到行政区域：" + adcode);
                }
                area = areaByCode;
                adcodeOld = adcode;
            }
        }
        areaSimpleVo.setId(area.getId() + "");
        areaSimpleVo.setName(area.getName());
        return Result.ok();
    }

    private String getPoint(Map pointMap) {
        String lng = pointMap.getOrDefault("lng","").toString();
        String lat = pointMap.getOrDefault("lat","").toString();
        return lng+","+lat;
    }

    /**
     * 视野内快递员围栏（电子围栏可视化，口径同机构围栏 bounds）。
     * 权限沿用既有「快递员范围保存」按钮码 courier:update（与菜单 25602 同码）。
     */
    @Operation(summary = "查询视野内快递员围栏")
    @GetMapping("/courier/scope/bounds")
    @SaCheckPermission("courier:update")
    public List<CourierScopeDto> findCourierScopeInBounds(
            @RequestParam(name = "minLng", required = false) Double minLng,
            @RequestParam(name = "minLat", required = false) Double minLat,
            @RequestParam(name = "maxLng", required = false) Double maxLng,
            @RequestParam(name = "maxLat", required = false) Double maxLat) {
        return ManagerRx.list(courierScopeFeign.findCourierScopeInBounds(minLng, minLat, maxLng, maxLat));
    }

    @Operation(summary = "获取快递员业务范围")
    @GetMapping("/courier/scope/{id}")
    @SaCheckPermission("courier:detail")
    public CourierScopeVo findAllCourierScope(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long userId = IdUtils.parseOrNull(id);
        if (userId == null) {
            throw new XfException("快递员ID不合法", 400);
        }
        // Feign 直接返回 List 可能为 null，统一通过 ManagerRx 安全取值
        List<CourierScopeDto> courierScopeDtoList = ManagerRx.list(courierScopeFeign.findAllCourierScope(null, id));
        // 区域 ID 来自 Feign DTO 字符串，非法项跳过而不是抛异常中断整个列表
        List<Long> areaIds = courierScopeDtoList.stream().map(dto -> IdUtils.parseOrNull(dto.getAreaId()))
                .filter(Objects::nonNull).collect(Collectors.toList());
        CourierScopeVo vo = new CourierScopeVo();
        // 远程调用直接返回 UserDTO，可能为 null，判空避免 NPE
        UserDTO user = userFeign.get(userId);
        if (user != null) {
            vo.setCourier(ManagerBeanUtil.parseUser2Vo(user, null, null));
        }
        //处理已选列表
        if (areaIds != null && areaIds.size() > 0) {
            // 远程调用直接返回 List，可能为 null，统一通过 ManagerRx 安全取值
            List<AreaDTO> areaDtoList = ManagerRx.list(areaFeign.findAll(null, areaIds));
            List<AreaSimpleVo> areas = areaDtoList.stream().map(ManagerBeanUtil::parseArea2Vo).collect(Collectors.toList());
            vo.setAreas(addMutiPoints(areas,courierScopeDtoList));
        }
        return vo;
    }

    private List<AreaSimpleVo> addMutiPoints(List<AreaSimpleVo> areas, List<CourierScopeDto> courierScopeDtoList) {
        for (AreaSimpleVo areaSimpleVo : areas) {
            for (CourierScopeDto courierScopeDto : courierScopeDtoList) {
                if (courierScopeDto.getAreaId().equals(areaSimpleVo.getId())){
                    areaSimpleVo.setMutiPoints(courierScopeDto.getMutiPoints());
                }
            }
        }
        return areas;
    }
}
