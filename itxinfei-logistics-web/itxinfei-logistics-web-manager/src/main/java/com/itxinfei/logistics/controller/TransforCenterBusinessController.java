package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.UserCreateDto;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportLineTypeDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Constant;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.DTO.angency.FleetDto;
import com.itxinfei.logistics.DTO.base.GoodsTypeDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckLicenseDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.agency.FleetFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineTypeFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckLicenseFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.user.DriverFeign;
import com.itxinfei.logistics.future.ManagerXfCompletableFuture;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.base.angency.AgencySimpleVo;
import com.itxinfei.logistics.vo.base.angency.AgencyVo;
import com.itxinfei.logistics.vo.base.businessHall.GoodsTypeVo;
import com.itxinfei.logistics.vo.base.transforCenter.business.*;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 转运中心管理-业务信息管理
 */
@RestController
@RequestMapping("transfor-center/bussiness")
@Tag(name = "转运中心管理-业务信息管理")
@Slf4j
public class TransforCenterBusinessController {
    @Autowired
    private TruckTypeFeign truckTypeFeign;
    @Autowired
    private GoodsTypeFeign goodsTypeFeign;
    @Autowired
    private TransportLineTypeFeign transportLineTypeFeign;
    @Autowired
    private FleetFeign fleetFeign;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private TruckFeign truckFeign;
    @Autowired
    private TransportTaskFeign transportTaskFeign;
    @Autowired
    private TruckLicenseFeign truckLicenseFeign;
    @Autowired
    private TransportLineFeign transportLineFeign;
    @Autowired
    private TransportTripsFeign transportTripsFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private DriverFeign driverFeign;

    @Operation(summary = "添加车辆类型")
    @PostMapping("/truckType")
    @SaCheckPermission("truck-type:create")
    public TruckTypeVo saveTruckType(@RequestBody TruckTypeVo vo) {
        TruckTypeDto dto = new TruckTypeDto();
        BeanUtils.copyProperties(vo, dto);
        if (vo.getGoodsTypes() != null) {
            dto.setGoodsTypeIds(vo.getGoodsTypes().stream().map(goodsTypeVo -> goodsTypeVo.getId()).collect(Collectors.toList()));
        }
        TruckTypeDto resultDto = truckTypeFeign.saveTruckType(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新车辆类型")
    @PutMapping("/truckType/{id}")
    @SaCheckPermission("truck-type:update")
    public TruckTypeVo updateTruckType(@PathVariable(name = "id") String id, @RequestBody TruckTypeVo vo) {
        vo.setId(id);
        TruckTypeDto dto = new TruckTypeDto();
        BeanUtils.copyProperties(vo, dto);
        if (vo.getGoodsTypes() != null) {
            dto.setGoodsTypeIds(vo.getGoodsTypes().stream().map(goodsTypeVo -> goodsTypeVo.getId()).collect(Collectors.toList()));
        }
        TruckTypeDto resultDto = truckTypeFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取车辆类型分页数据")
    @GetMapping("/truckType/page")
    @SaCheckPermission("truck-type:list")
    public PageResponse<TruckTypeVo> findTruckTypeByPage(@RequestParam(name = "page") Integer page, @RequestParam(name = "pageSize") Integer pageSize, @RequestParam(name = "name", required = false) String name, @RequestParam(name = "allowableLoad", required = false) BigDecimal allowableLoad, @RequestParam(name = "allowableVolume", required = false) BigDecimal allowableVolume, @RequestParam(name = "status", required = false) Integer status) {
        // 说明：当前按载重/体积精确匹配查询；如需上下区间浮动查询可在 service 层扩展 between 条件
        // status 不传时下游查全部（含停用），供档案页状态筛选
        PageResponse<TruckTypeDto> truckTypeDtoPage = truckTypeFeign.findByPage(page, pageSize, name, allowableLoad, allowableVolume, status);
        Set<String> goodsTypeSet = new HashSet<>();
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        List<TruckTypeDto> truckTypeDtoList = ManagerRx.items(truckTypeDtoPage);
        truckTypeDtoList.forEach(dto -> {
            if (dto.getGoodsTypeIds() != null) {
                goodsTypeSet.addAll(dto.getGoodsTypeIds());
            }
        });
        //处理货物类型数据
        CompletableFuture<Map> goodsTypeFuture = null;
        if (goodsTypeSet.size() > 0) {
            goodsTypeFuture = ManagerXfCompletableFuture.goodsTypeMapFuture(goodsTypeFeign, goodsTypeSet);
            CompletableFuture.allOf(goodsTypeFuture).join();
        }
        CompletableFuture<Map> finalGoodsTypeFuture = goodsTypeFuture;
        List<TruckTypeVo> truckTypeVoList = truckTypeDtoList.stream().map(dto -> {
            TruckTypeVo vo = new TruckTypeVo();
            BeanUtils.copyProperties(dto, vo);
            try {
                if (dto.getGoodsTypeIds() != null) {
                    List<GoodsTypeVo> goodsTypeVoList = new ArrayList<>();
                    for (String goodsTypeId : dto.getGoodsTypeIds()) {
                        goodsTypeVoList.add(finalGoodsTypeFuture == null ? null : (GoodsTypeVo) finalGoodsTypeFuture.get().get(goodsTypeId));
                    }
                    vo.setGoodsTypes(goodsTypeVoList);
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
            return vo;
        }).collect(Collectors.toList());

        return PageResponse.<TruckTypeVo>builder().items(truckTypeVoList).page(page).pagesize(pageSize)
                .pages(truckTypeDtoPage != null ? truckTypeDtoPage.getPages() : 0L)
                .counts(truckTypeDtoPage != null ? truckTypeDtoPage.getCounts() : 0L).build();
    }

    @Operation(summary = "获取车辆类型详情")
    @GetMapping("/truckType/{id}")
    @SaCheckPermission("truck-type:detail")
    public TruckTypeVo findTruckTypeById(@PathVariable(name = "id") String id) {
        TruckTypeDto dto = truckTypeFeign.fineById(id);
        TruckTypeVo vo = new TruckTypeVo();
        BeanUtils.copyProperties(dto, vo);
        //处理关联数据
        if (dto.getGoodsTypeIds() != null && dto.getGoodsTypeIds().size() > 0) {
            CompletableFuture<List<GoodsTypeDto>> goodsTypeFuture = ManagerXfCompletableFuture.goodsTypeListFuture(goodsTypeFeign, dto.getGoodsTypeIds());
            CompletableFuture.allOf(goodsTypeFuture);
            try {
                vo.setGoodsTypes(goodsTypeFuture.get().stream().map(goodsTypeDto -> {
                    GoodsTypeVo goodsTypeVo = new GoodsTypeVo();
                    BeanUtils.copyProperties(goodsTypeDto, goodsTypeVo);
                    return goodsTypeVo;
                }).collect(Collectors.toList()));
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
        }
        return vo;
    }

    @Operation(summary = "删除车辆类型")
    @DeleteMapping("/truckType/{id}")
    @SaCheckPermission("truck-type:delete")
    public Result deleteTruckType(@PathVariable(name = "id") String id) {
        // 说明：车辆类型关联校验（存在关联车辆/货物类型时禁止删除）已在 itxinfei-logistics-base disable 侧实现
        truckTypeFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "启用车辆类型")
    @PutMapping("/truckType/{id}/enable")
    @SaCheckPermission("truck-type:update")
    public Result enableTruckType(@PathVariable(name = "id") String id) {
        // 停用为可逆软删，启用恢复其在档案与下拉中的可见性
        return truckTypeFeign.enable(id);
    }

    @Operation(summary = "添加货物类型")
    @PostMapping("/goodsType")
    @SaCheckPermission("goods-type:create")
    public GoodsTypeVo saveGoodsType(@RequestBody GoodsTypeVo vo) {
        GoodsTypeDto dto = new GoodsTypeDto();
        BeanUtils.copyProperties(vo, dto);
        GoodsTypeDto resultDto = goodsTypeFeign.saveGoodsType(dto);
        GoodsTypeVo resultVo = new GoodsTypeVo();
        BeanUtils.copyProperties(resultDto, resultVo);
        return resultVo;
    }

    @Operation(summary = "更新货物类型")
    @PutMapping("/goodsType/{id}")
    @SaCheckPermission("goods-type:update")
    public GoodsTypeVo updateGoodsType(@PathVariable(name = "id") String id, @RequestBody GoodsTypeVo vo) {
        vo.setId(id);
        GoodsTypeDto dto = new GoodsTypeDto();
        BeanUtils.copyProperties(vo, dto);
        GoodsTypeDto resultDto = goodsTypeFeign.update(id, dto);
        GoodsTypeVo resultVo = new GoodsTypeVo();
        BeanUtils.copyProperties(resultDto, resultVo);
        return resultVo;
    }

    @Operation(summary = "获取货物类型分页数据")
    @GetMapping("/goodsType/page")
    @SaCheckPermission("goods-type:list")
    public PageResponse<GoodsTypeVo> findGoodsTypeByPage(@RequestParam(name = "page") Integer page,
                                                         @RequestParam(name = "pageSize") Integer pageSize,
                                                         @RequestParam(name = "name", required = false) String name,
                                                         @RequestParam(name = "status", required = false) Integer status) {
        // 货物类型与车辆类型的关联在车型页维护，管理端货物类型列表不回填关联车型
        // status 不传时下游查全部（含停用），供档案页状态筛选
        PageResponse<GoodsTypeDto> dtoPage =
                goodsTypeFeign.findByPage(page, pageSize, name, null, null, status);
        List<GoodsTypeVo> voList = ManagerRx.items(dtoPage).stream().map(dto -> {
            GoodsTypeVo vo = new GoodsTypeVo();
            BeanUtils.copyProperties(dto, vo);
            return vo;
        }).collect(Collectors.toList());
        return PageResponse.<GoodsTypeVo>builder()
                .items(voList).page(page).pagesize(pageSize)
                .pages(dtoPage != null ? dtoPage.getPages() : 0L)
                .counts(dtoPage != null ? dtoPage.getCounts() : 0L).build();
    }

    @Operation(summary = "获取货物类型详情")
    @GetMapping("/goodsType/{id}")
    @SaCheckPermission("goods-type:detail")
    public GoodsTypeVo findGoodsTypeById(@PathVariable(name = "id") String id) {
        GoodsTypeDto dto = goodsTypeFeign.fineById(id);
        if (dto == null) {
            return null;
        }
        GoodsTypeVo vo = new GoodsTypeVo();
        BeanUtils.copyProperties(dto, vo);
        return vo;
    }

    @Operation(summary = "删除货物类型")
    @DeleteMapping("/goodsType/{id}")
    @SaCheckPermission("goods-type:delete")
    public Result deleteGoodsType(@PathVariable(name = "id") String id) {
        // 下游 disable 带关联校验：已被车辆类型关联时返回 400，Result 直接透传给前端提示
        return goodsTypeFeign.disable(id);
    }

    @Operation(summary = "启用货物类型")
    @PutMapping("/goodsType/{id}/enable")
    @SaCheckPermission("goods-type:update")
    public Result enableGoodsType(@PathVariable(name = "id") String id) {
        // 停用为可逆软删，启用恢复其在档案与下拉中的可见性
        return goodsTypeFeign.enable(id);
    }

    @Operation(summary = "添加线路类型")
    @PostMapping("/transportLineType")
    @SaCheckPermission("transport-line-type:create")
    public TransportLineTypeVo saveTransportLineType(@RequestBody TransportLineTypeVo vo) {
        TransportLineTypeDto dto = new TransportLineTypeDto();
        BeanUtils.copyProperties(vo, dto);
        // 更新人信息从网关透传的 userid 请求头获取（RequestContext）
        String currentUserId = RequestContext.getUserId();
        dto.setUpdater(currentUserId != null ? currentUserId : "system");
        TransportLineTypeDto resultDto = transportLineTypeFeign.saveTransportLineType(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新线路类型")
    @PutMapping("/transportLineType/{id}")
    @SaCheckPermission("transport-line-type:update")
    public TransportLineTypeVo updateTransportLineType(@PathVariable(name = "id") String id, @RequestBody TransportLineTypeVo vo) {
        vo.setId(id);
        TransportLineTypeDto dto = new TransportLineTypeDto();
        BeanUtils.copyProperties(vo, dto);
        TransportLineTypeDto resultDto = transportLineTypeFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取线路类型分页数据")
    @GetMapping("/transportLineType/page")
    @SaCheckPermission("transport-line-type:list")
    public PageResponse<TransportLineTypeVo> findTransportLineTypeByPage(@RequestParam(name = "page") Integer page, @RequestParam(name = "pageSize") Integer pageSize, @RequestParam(name = "typeNumber", required = false) String typeNumber, @RequestParam(name = "name", required = false) String name, @RequestParam(name = "agencyType", required = false) Integer agencyType, @RequestParam(name = "status", required = false) Integer status) {
        // status 不传时下游查全部（含停用），供档案页状态筛选
        PageResponse<TransportLineTypeDto> transportLineTypeDtoPage = transportLineTypeFeign.findByPage(page, pageSize, typeNumber, name, agencyType, status);
        //加工数据
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        List<TransportLineTypeDto> transportLineTypeDtoList = ManagerRx.items(transportLineTypeDtoPage);
        Set<String> userSet = new HashSet<>();
        transportLineTypeDtoList.forEach(transportLineTypeDto -> {
            if (transportLineTypeDto.getUpdater() != null) {
                userSet.add(transportLineTypeDto.getUpdater());
            }
        });
        CompletableFuture<Map> userFuture = ManagerXfCompletableFuture.userMapFuture(userFeign, userSet, null, null, null);
        CompletableFuture.allOf(userFuture).join();
        List<TransportLineTypeVo> transportLineTypeVoList = transportLineTypeDtoList.stream().map(transportLineTypeDto -> {
            TransportLineTypeVo vo = new TransportLineTypeVo();
            BeanUtils.copyProperties(transportLineTypeDto, vo);
            if (transportLineTypeDto.getUpdater() != null) {
                try {
                    vo.setUpdater((SysUserVo) userFuture.get().get(transportLineTypeDto.getUpdater()));
                } catch (Exception e) {
                    // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                    log.error("操作异常", e);
                }
            }
            if (transportLineTypeDto.getLastUpdateTime() != null) {
                vo.setLastUpdateTime(transportLineTypeDto.getLastUpdateTime().format(DateTimeFormatter.ofPattern(Constant.STAND_DATE_TIME_FORMAT)));
            }
            if (transportLineTypeDto.getStartAgencyType() != null) {
                OrgType startType = OrgType.getEnumByType(transportLineTypeDto.getStartAgencyType());
                vo.setStartAgencyTypeName(startType == null ? null : startType.getName());
            }
            if (transportLineTypeDto.getEndAgencyType() != null) {
                OrgType endType = OrgType.getEnumByType(transportLineTypeDto.getEndAgencyType());
                vo.setEndAgencyTypeName(endType == null ? null : endType.getName());
            }
            return vo;
        }).collect(Collectors.toList());

        return PageResponse.<TransportLineTypeVo>builder().items(transportLineTypeVoList)
                .counts(transportLineTypeDtoPage != null ? transportLineTypeDtoPage.getCounts() : 0L)
                .page(page).pagesize(pageSize)
                .pages(transportLineTypeDtoPage != null ? transportLineTypeDtoPage.getPages() : 0L).build();
    }

    @Operation(summary = "获取线路类型详情")
    @GetMapping("/transportLineType/{id}")
    @SaCheckPermission("transport-line-type:detail")
    public TransportLineTypeVo findTransportLineTypeById(@PathVariable(name = "id") String id) {
        TransportLineTypeDto dto = transportLineTypeFeign.fineById(id);
        TransportLineTypeVo vo = new TransportLineTypeVo();
        BeanUtils.copyProperties(dto, vo);
        if (dto.getLastUpdateTime() != null) {
            vo.setLastUpdateTime(dto.getLastUpdateTime().format(DateTimeFormatter.ofPattern(Constant.STAND_DATE_TIME_FORMAT)));
        }
        if (dto.getStartAgencyType() != null) {
            OrgType startType = OrgType.getEnumByType(dto.getStartAgencyType());
            vo.setStartAgencyTypeName(startType == null ? null : startType.getName());
        }
        if (dto.getEndAgencyType() != null) {
            OrgType endType = OrgType.getEnumByType(dto.getEndAgencyType());
            vo.setEndAgencyTypeName(endType == null ? null : endType.getName());
        }
        Long updaterId = IdUtils.parseOrNull(dto.getUpdater());
        if (updaterId != null) {
            // 远程调用直接返回 UserDTO，可能为 null，判空避免 NPE
            UserDTO updater = userFeign.get(updaterId);
            if (updater != null) {
                vo.setUpdater(ManagerBeanUtil.parseUser2Vo(updater, null, null));
            }
        }
        return vo;
    }

    @Operation(summary = "删除线路类型")
    @DeleteMapping("/transportLineType/{id}")
    @SaCheckPermission("transport-line-type:delete")
    public Result deleteTransportLineType(@PathVariable(name = "id") String id) {
        // 说明：线路类型关联校验（存在关联线路时禁止删除）已在 itxinfei-logistics-base disable 侧实现
        transportLineTypeFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "启用线路类型")
    @PutMapping("/transportLineType/{id}/enable")
    @SaCheckPermission("transport-line-type:update")
    public Result enableTransportLineType(@PathVariable(name = "id") String id) {
        // 停用为可逆软删，启用恢复其在档案与下拉中的可见性
        return transportLineTypeFeign.enable(id);
    }

    @Operation(summary = "添加车队")
    @PostMapping("/fleet")
    @SaCheckPermission("fleet:create")
    public FleetVo saveFleet(@RequestBody FleetVo vo) {
        FleetDto dto = new FleetDto();
        BeanUtils.copyProperties(vo, dto);
        if (vo.getManager() != null) {
            dto.setManager(vo.getManager().getUserId());
        }
        if (vo.getAgency() != null) {
            dto.setAgencyId(vo.getAgency().getId());
        }
        // 所属机构：base_fleet.org_id NOT NULL，前端未传时按当前登录用户反查所属机构，缺省回退为 1
        if (dto.getAgencyId() == null) {
            String currentUserId = RequestContext.getUserId();
            String currentAgencyId = "1";
            if (currentUserId != null) {
                // 登录态串统一走 IdUtils：解析失败按缺省机构回退，不再抛 NFE
                Long uid = IdUtils.parseOrNull(currentUserId);
                if (uid != null) {
                    UserDTO currentUser = userFeign.get(uid);
                    if (currentUser != null && currentUser.getOrgId() != null) {
                        currentAgencyId = String.valueOf(currentUser.getOrgId());
                    }
                }
            }
            dto.setAgencyId(currentAgencyId);
        }
        FleetDto resultDto = fleetFeign.saveAgencyType(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新车队信息")
    @PutMapping("/fleet/{id}")
    @SaCheckPermission("fleet:update")
    public FleetVo updateFleet(@PathVariable(name = "id") String id, @RequestBody FleetVo vo) {
        vo.setId(id);
        FleetDto dto = new FleetDto();
        BeanUtils.copyProperties(vo, dto);
        if (vo.getManager() != null) {
            dto.setManager(vo.getManager().getUserId());
        }
        if (vo.getAgency() != null) {
            dto.setAgencyId(vo.getAgency().getId());
        }
        // 所属机构：base_fleet.org_id NOT NULL，前端未传时不覆盖已有值，为空才按当前登录用户反查（缺省回退 1）
        if (dto.getAgencyId() == null) {
            String currentUserId = RequestContext.getUserId();
            String currentAgencyId = "1";
            if (currentUserId != null) {
                // 登录态串统一走 IdUtils：解析失败按缺省机构回退，不再抛 NFE
                Long uid = IdUtils.parseOrNull(currentUserId);
                if (uid != null) {
                    UserDTO currentUser = userFeign.get(uid);
                    if (currentUser != null && currentUser.getOrgId() != null) {
                        currentAgencyId = String.valueOf(currentUser.getOrgId());
                    }
                }
            }
            dto.setAgencyId(currentAgencyId);
        }
        FleetDto resultDto = fleetFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取车队分页数据")
    @GetMapping("/fleet/page")
    @SaCheckPermission("fleet:list")
    public PageResponse<FleetVo> findFleetByPage(@RequestParam(name = "page") Integer page, @RequestParam(name = "pageSize") Integer pageSize, @RequestParam(name = "name", required = false) String name, @RequestParam(name = "manager", required = false) String manager, @RequestParam(name = "fleetNumber", required = false) String fleetNumber, @RequestParam(name = "status", required = false) Integer status) {
        // status 不传时下游查全部（含停用），供档案页状态筛选
        PageResponse<FleetDto> fleetDtoPage = fleetFeign.findByPage(page, pageSize, name, fleetNumber, manager, status);
        //加工数据
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        List<FleetDto> fleetDtoList = ManagerRx.items(fleetDtoPage);
        Set<Long> agencySet = new HashSet<>();
        Set<String> userSet = new HashSet<>();
        fleetDtoList.forEach(fleetDto -> {
            Long agencyId = IdUtils.parseOrNull(fleetDto.getAgencyId());
            if (agencyId != null) {
                agencySet.add(agencyId);
            }
            if (fleetDto.getManager() != null) {
                userSet.add(fleetDto.getManager());
            }
        });
        CompletableFuture<Map> agencyFuture = ManagerXfCompletableFuture.agencyMapFuture(orgFeign, agencySet);
        CompletableFuture<Map> userFuture = ManagerXfCompletableFuture.userMapFuture(userFeign, userSet, null, null, null);
        CompletableFuture.allOf(agencyFuture, userFuture).join();
        List<FleetVo> fleetVoList = fleetDtoList.stream().map(fleetDto -> {
            FleetVo vo = new FleetVo();
            BeanUtils.copyProperties(fleetDto, vo);
            try {
                if (fleetDto.getAgencyId() != null) {
                    // agencyMapFuture 产出的是 AgencyVo（与 AgencySimpleVo 平级，不能强转），按同名字段拷贝
                    Object agencyObj = agencyFuture.get().get(fleetDto.getAgencyId());
                    if (agencyObj instanceof AgencyVo agencyVo) {
                        AgencySimpleVo simpleVo = new AgencySimpleVo();
                        BeanUtils.copyProperties(agencyVo, simpleVo);
                        vo.setAgency(simpleVo);
                    }
                }
                if (fleetDto.getManager() != null) {
                    vo.setManager((SysUserVo) userFuture.get().get(fleetDto.getManager()));
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
            vo.setTruckCount(truckFeign.count(fleetDto.getId()));
            vo.setDriverCount(driverFeign.count(fleetDto.getId()));
            return vo;
        }).collect(Collectors.toList());
        return PageResponse.<FleetVo>builder().items(fleetVoList).page(page).pagesize(pageSize)
                .counts(fleetDtoPage != null ? fleetDtoPage.getCounts() : 0L)
                .pages(fleetDtoPage != null ? fleetDtoPage.getPages() : 0L).build();
    }

    @Operation(summary = "获取车队详情")
    @GetMapping("/fleet/{id}")
    @SaCheckPermission("fleet:detail")
    public FleetVo findFleetById(@PathVariable(name = "id") String id) {
        FleetDto dto = fleetFeign.fineById(id);
        FleetVo vo = new FleetVo();
        BeanUtils.copyProperties(dto, vo);
        //负责人信息（manager 契约为用户 id；历史脏数据可能是姓名等非数字，非法值跳过富化避免 500）
        Long managerId = IdUtils.parseOrNull(dto.getManager());
        if (managerId != null) {
            // 远程调用直接返回 UserDTO，可能为 null，判空避免 NPE
            UserDTO manager = userFeign.get(managerId);
            if (manager != null) {
                vo.setManager(ManagerBeanUtil.parseUser2Vo(manager, null, null));
            }
        }
        //机构信息
        Long agencyId = IdUtils.parseOrNull(dto.getAgencyId());
        if (agencyId != null) {
            // 远程调用直接返回 OrgDTO，可能为 null，判空避免 NPE
            OrgDTO agency = orgFeign.get(agencyId);
            if (agency != null) {
                vo.setAgency(ManagerBeanUtil.parseOrg2SimpleVo(agency));
            }
        }
        vo.setTruckCount(truckFeign.count(dto.getId()));
        vo.setDriverCount(driverFeign.count(dto.getId()));
        return vo;
    }

    @Operation(summary = "删除车队")
    @DeleteMapping("/fleet/{id}")
    @SaCheckPermission("fleet:delete")
    public Result deleteFleet(@PathVariable(name = "id") String id) {
        fleetFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "启用车队")
    @PutMapping("/fleet/{id}/enable")
    @SaCheckPermission("fleet:update")
    public Result enableFleet(@PathVariable(name = "id") String id) {
        // 停用为可逆软删，启用恢复其在档案与下拉中的可见性
        return fleetFeign.enable(id);
    }

    @Operation(summary = "添加车辆")
    @PostMapping("/truck")
    @SaCheckPermission("truck:create")
    public TruckVo saveTruck(@RequestBody TruckVo vo) {
        TruckDto dto = new TruckDto();
        BeanUtils.copyProperties(vo, dto);
        // 在线状态/最后心跳为只读权威字段（北斗心跳维护），忽略任何入参，防伪造上线
        dto.setOnlineStatus(null);
        dto.setLastHeartbeatTime(null);
        if (vo.getFleet() != null) {
            dto.setFleetId(vo.getFleet().getId());
        }
        if (vo.getTruckType() != null) {
            dto.setTruckTypeId(vo.getTruckType().getId());
        }
        // 行驶证信息由 /truck/{id}/license 单独维护，此处不再透传
        TruckDto resultDto = truckFeign.saveTruck(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新车辆信息")
    @PutMapping("/truck/{id}")
    @SaCheckPermission("truck:update")
    public TruckVo updateTruck(@PathVariable(name = "id") String id, @RequestBody TruckVo vo) {
        vo.setId(id);
        TruckDto dto = new TruckDto();
        BeanUtils.copyProperties(vo, dto);
        // 在线状态/最后心跳为只读权威字段（北斗心跳维护），忽略任何入参，防伪造上线
        dto.setOnlineStatus(null);
        dto.setLastHeartbeatTime(null);
        if (vo.getFleet() != null) {
            dto.setFleetId(vo.getFleet().getId());
        }
        if (vo.getTruckType() != null) {
            dto.setTruckTypeId(vo.getTruckType().getId());
        }
        // 行驶证信息由 /truck/{id}/license 单独维护，此处不再透传
        TruckDto resultDto = truckFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取车辆分页数据")
    @GetMapping("/truck/page")
    @SaCheckPermission("truck:list")
    public PageResponse<TruckVo> findTruckByPage(@RequestParam(name = "page") Integer page, @RequestParam(name = "pageSize") Integer pageSize, @RequestParam(name = "truckTypeId", required = false) String truckTypeId, @RequestParam(name = "licensePlate", required = false) String licensePlate, @RequestParam(name = "fleetId", required = false) String fleetId) {
        PageResponse<TruckDto> truckDtoPage = truckFeign.findByPage(page, pageSize, truckTypeId, licensePlate, fleetId);
        //加工数据
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        List<TruckDto> truckDtoList = ManagerRx.items(truckDtoPage);
        Set<String> truckTypeSet = new HashSet<>();
        Set<String> fleetSet = new HashSet<>();
        truckDtoList.forEach(truckDto -> {
            if (truckDto.getFleetId() != null) {
                fleetSet.add(truckDto.getFleetId());
            }
            if (truckDto.getTruckTypeId() != null) {
                truckTypeSet.add(truckDto.getTruckTypeId());
            }
        });
        CompletableFuture<Map> fleetFuture = ManagerXfCompletableFuture.fleetMapFuture(fleetFeign, fleetSet, null);
        CompletableFuture<Map> truckTypeFuture = ManagerXfCompletableFuture.truckTypeMapFuture(truckTypeFeign, truckTypeSet);
        CompletableFuture.allOf(fleetFuture, truckTypeFuture).join();
        List<TruckVo> truckVoList = truckDtoList.stream().map(dto -> {
            TruckVo vo = new TruckVo();
            BeanUtils.copyProperties(dto, vo);
            try {
                if (dto.getTruckTypeId() != null) {
                    vo.setTruckType((TruckTypeVo) truckTypeFuture.get().get(dto.getTruckTypeId()));
                }
                if (dto.getFleetId() != null) {
                    vo.setFleet((FleetVo) fleetFuture.get().get(dto.getFleetId()));
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
            return vo;
        }).collect(Collectors.toList());
        return PageResponse.<TruckVo>builder().items(truckVoList).page(page).pagesize(pageSize)
                .counts(truckDtoPage != null ? truckDtoPage.getCounts() : 0L)
                .pages(truckDtoPage != null ? truckDtoPage.getPages() : 0L).build();
    }

    @Operation(summary = "获取车辆详情")
    @GetMapping("/truck/{id}")
    @SaCheckPermission("truck:detail")
    public TruckVo findTruckById(@PathVariable(name = "id") String id) {
        TruckDto dto = truckFeign.fineById(id);
        // 车辆不存在显式报错，避免 copyProperties(null) 落成 500
        if (dto == null) {
            throw new XfException("车辆不存在或服务异常，请刷新后重试", 400);
        }
        TruckVo vo = new TruckVo();
        BeanUtils.copyProperties(dto, vo);
        //加工数据
        List<CompletableFuture> futureList = new ArrayList<>();
        if (dto.getFleetId() != null) {
            futureList.add(ManagerXfCompletableFuture.fleetFuture(fleetFeign, dto.getFleetId()));
        }
        if (dto.getTruckTypeId() != null) {
            futureList.add(ManagerXfCompletableFuture.truckTypeFuture(truckTypeFeign, dto.getTruckTypeId()));
        }
        try {
            CompletableFuture.allOf(futureList.toArray(new CompletableFuture[0])).join();
        } catch (Exception e) {
            // 补数聚合失败不拖垮主详情：原来 join() 在 try 之外，任一 future 异常整个接口 500
            log.error("[车辆详情] 聚合补数失败: truckId={}", id, e);
        }
        futureList.forEach(future -> {
            try {
                Object result = future.get();
                if (result instanceof TruckTypeVo) {
                    vo.setTruckType((TruckTypeVo) result);
                }
                if (result instanceof FleetVo) {
                    vo.setFleet((FleetVo) result);
                    if (vo.getFleet() != null && vo.getFleet().getAgency() != null && StringUtils.isNotEmpty(vo.getFleet().getAgency().getId())) {
                        // 远程调用直接返回 OrgDTO，可能为 null；外部串统一走 IdUtils 解析，判空避免 NPE
                        Long agencyId = IdUtils.parseOrNull(vo.getFleet().getAgency().getId());
                        OrgDTO fleetAgency = agencyId == null ? null : orgFeign.get(agencyId);
                        if (fleetAgency != null) {
                            vo.setAgency(ManagerBeanUtil.parseOrg2Vo(fleetAgency, null, null));
                        }
                    }
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }

        });
        // 工作状态真实化：口径与 OPS-3 一致（进行中=在途，待执行也算占用，下限空闲）
        vo.setWorkStatus(resolveTruckWorkStatus(IdUtils.parseOrNull(dto.getId())));
        // 满载率/证照有效期无数据源（TruckDto 未含相应字段），置空由前端显示「--」，不再展示假值误导
        vo.setLoadStatus(null);
        vo.setExpireStatus(null);
        return vo;
    }

    /**
     * 车辆工作状态：存在进行中任务=在途；否则存在待执行任务=待执行；都没有=空闲。
     */
    private String resolveTruckWorkStatus(Long truckId) {
        if (truckId == null) {
            return null;
        }
        TaskTransportDTO query = new TaskTransportDTO();
        query.setTruckId(truckId);
        List<TaskTransportDTO> tasks = transportTaskFeign.findAll(query);
        if (tasks == null || tasks.isEmpty()) {
            return "空闲";
        }
        boolean processing = tasks.stream()
                .anyMatch(t -> t != null && TransportTaskStatus.PROCESSING.getCode().equals(t.getStatus()));
        if (processing) {
            return "在途";
        }
        boolean pending = tasks.stream()
                .anyMatch(t -> t != null && TransportTaskStatus.PENDING.getCode().equals(t.getStatus()));
        return pending ? "待执行" : "空闲";
    }

    /**
     * 日期入参解析：格式错误返回 400，避免 LocalDate.parse 抛 DateTimeParseException 落成 500。
     */
    private LocalDate parseDateParam(String value, String fieldName) {
        try {
            return LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (Exception e) {
            throw new XfException(fieldName + "格式不正确，应为 yyyy-MM-dd", 400);
        }
    }

    @Operation(summary = "删除车辆")
    @DeleteMapping("/truck/{id}")
    @SaCheckPermission("truck:delete")
    public Result deleteTruck(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 返回 400，避免 Long.valueOf 抛 NumberFormatException 落成 500
        Long truckId = IdUtils.parseOrNull(id);
        if (truckId == null) {
            return Result.error(400, "车辆ID不合法");
        }
        // 在途任务校验：车辆存在进行中/待确认的运输任务时禁止删除，防止运力数据不一致
        TaskTransportDTO query = new TaskTransportDTO();
        query.setTruckId(truckId);
        List<TaskTransportDTO> taskList = transportTaskFeign.findAll(query);
        if (taskList != null) {
            for (TaskTransportDTO task : taskList) {
                if (task.getStatus() != null
                        && (TransportTaskStatus.PROCESSING.getCode().equals(task.getStatus())
                            || TransportTaskStatus.CONFIRM.getCode().equals(task.getStatus())
                            || TransportTaskStatus.PENDING.getCode().equals(task.getStatus()))) {
                    log.warn("[车辆] 车辆[{}]存在未完成的运输任务[{}]（状态[{}]），禁止删除",
                        id, task.getId(), task.getStatus());
                    return Result.error(400, "该车辆存在未完成的运输任务，无法删除");
                }
            }
        }
        truckFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "保存车辆行驶证信息")
    @PostMapping("/truck/{id}/license")
    @SaCheckPermission("truck:update")
    public TruckLicenseVo saveTruckLicense(@PathVariable(name = "id") String id, @RequestBody TruckLicenseVo vo) {
        TruckLicenseDto dto = new TruckLicenseDto();
        BeanUtils.copyProperties(vo, dto);
        // 证件号仍为脱敏形态（用户未查看明文直接保存）→ 视为未提供，不覆盖库中值（CMP-01③ 保护）
        if (SensitiveMasker.isMasked(dto.getEngineNumber())) {
            dto.setEngineNumber(null);
        }
        if (SensitiveMasker.isMasked(dto.getTransportCertificateNumber())) {
            dto.setTransportCertificateNumber(null);
        }
        dto.setTruckId(id);
        TruckDto truckDto = truckFeign.fineById(id);
        // 车辆不存在或 base 服务降级返回 null：显式 400，避免下一行 NPE 落成 500
        if (truckDto == null) {
            throw new XfException("车辆不存在或服务异常，请刷新后重试", 400);
        }
        dto.setId(truckDto.getTruckLicenseId());
        //加工数据
        if (StringUtils.isNotEmpty(vo.getExpirationDate())) {
            dto.setExpirationDate(parseDateParam(vo.getExpirationDate(), "行驶证有效期"));
        }
        if (StringUtils.isNotEmpty(vo.getMandatoryScrap())) {
            dto.setMandatoryScrap(parseDateParam(vo.getMandatoryScrap(), "强制报废日期"));
        }
        if (StringUtils.isNotEmpty(vo.getRegistrationDate())) {
            dto.setRegistrationDate(parseDateParam(vo.getRegistrationDate(), "注册日期"));
        }
        if (StringUtils.isNotEmpty(vo.getValidityPeriod())) {
            dto.setValidityPeriod(parseDateParam(vo.getValidityPeriod(), "年检有效期"));
        }
        TruckLicenseDto resultDto = truckLicenseFeign.saveTruckLicense(dto);
        BeanUtils.copyProperties(resultDto, vo);
        maskTruckLicenseVo(vo);
        return vo;
    }

    @Operation(summary = "获取车辆行驶证详情")
    @GetMapping("/truck/{id}/license")
    @SaCheckPermission("truck:detail")
    public TruckLicenseVo findTruckLicenseById(@PathVariable(name = "id") String id) {
        return maskTruckLicenseVo(loadTruckLicenseVo(id));
    }

    @Operation(summary = "查看车辆行驶证证件号明文（敏感操作，独立权限+审计）")
    @GetMapping("/truck/{id}/license/plaintext")
    @SaCheckPermission("truck:reveal")
    public Result revealTruckLicense(@PathVariable(name = "id") String id) {
        return Result.ok().put("data", loadTruckLicenseVo(id));
    }

    /**
     * 车辆行驶证明文加载（详情脱敏与明文查看共用同一数据源，避免两套口径）。
     */
    private TruckLicenseVo loadTruckLicenseVo(String id) {
        TruckDto dto = truckFeign.fineById(id);
        // 车辆不存在或 base 降级返回 null：按"无证照"契约返回空对象，避免 NPE 500
        if (dto == null) {
            return new TruckLicenseVo();
        }
        TruckLicenseDto truckLicenseDto = null;
        if (StringUtils.isNotEmpty(dto.getTruckLicenseId())) {
            truckLicenseDto = truckLicenseFeign.fineById(dto.getTruckLicenseId());
        }
        TruckLicenseVo vo = new TruckLicenseVo();
        if (truckLicenseDto != null) {
            BeanUtils.copyProperties(truckLicenseDto, vo);
            if (truckLicenseDto.getRegistrationDate() != null) {
                vo.setRegistrationDate(truckLicenseDto.getRegistrationDate().format(DateTimeFormatter.ISO_LOCAL_DATE));
            }
            if (truckLicenseDto.getExpirationDate() != null) {
                vo.setExpirationDate(truckLicenseDto.getExpirationDate().format(DateTimeFormatter.ISO_LOCAL_DATE));
            }
            if (truckLicenseDto.getMandatoryScrap() != null) {
                vo.setMandatoryScrap(truckLicenseDto.getMandatoryScrap().format(DateTimeFormatter.ISO_LOCAL_DATE));
            }
            if (truckLicenseDto.getValidityPeriod() != null) {
                vo.setValidityPeriod(truckLicenseDto.getValidityPeriod().format(DateTimeFormatter.ISO_LOCAL_DATE));
            }
        }
        return vo;
    }

    /** 车辆行驶证证件号展示脱敏（CMP-01③）：发动机编号 / 道路运输证号 */
    private TruckLicenseVo maskTruckLicenseVo(TruckLicenseVo vo) {
        vo.setEngineNumber(SensitiveMasker.maskCertNo(vo.getEngineNumber()));
        vo.setTransportCertificateNumber(SensitiveMasker.maskCertNo(vo.getTransportCertificateNumber()));
        return vo;
    }

    @Operation(summary = "获取车辆车次信息")
    @GetMapping("/truck/{id}/transportTrips")
    @SaCheckPermission("truck:detail")
    public List<TruckDriverVo> findTruckTransportTrips(@PathVariable(name = "id") String id) {
        List<TruckDriverVo> voList = new ArrayList<>();
        List<TransportTripsTruckDriverDto> tripsTruckDriverList = transportTripsFeign.findAllTruckDriverTransportTrips(null, id, null, null);
        if (tripsTruckDriverList == null) {
            return voList; // 远程调用失败(null)，返回空列表
        }
        tripsTruckDriverList.forEach(transportTripsTruckDriverDto -> {
            TransportTripsDto transportTripsDto = transportTripsFeign.fineById(transportTripsTruckDriverDto.getTransportTripsId());
            if (transportTripsDto != null) {
                TransportLineDto transportLineDto = transportLineFeign.fineById(transportTripsDto.getTransportLineId());
                if (transportLineDto != null) {
                    TruckDriverVo vo = new TruckDriverVo();
                    TransportTripsVo transportTripsVo = new TransportTripsVo();
                    BeanUtils.copyProperties(transportTripsDto, transportTripsVo);
                    TransportLineVo transportLineVo = new TransportLineVo();
                    BeanUtils.copyProperties(transportLineDto, transportLineVo);
                    vo.setTransportTrips(transportTripsVo);
                    vo.setTransportLine(transportLineVo);
                    voList.add(vo);
                }
            }
        });
        return voList;
    }

    @Operation(summary = "添加线路")
    @PostMapping("/transportLine")
    @SaCheckPermission("transport-line:create")
    public TransportLineVo saveTransportLine(@RequestBody TransportLineVo vo) {
        TransportLineDto dto = new TransportLineDto();
        BeanUtils.copyProperties(vo, dto);
        if (vo.getAgency() != null) {
            dto.setAgencyId(vo.getAgency().getId());
        }
        if (vo.getStartAgency() != null) {
            dto.setStartAgencyId(vo.getStartAgency().getId());
        }
        if (vo.getEndAgency() != null) {
            dto.setEndAgencyId(vo.getEndAgency().getId());
        }
        if (vo.getTransportLineType() != null) {
            dto.setTransportLineTypeId(vo.getTransportLineType().getId());
        }
        // 所属机构：新栈网关不透传 orgId 头，按当前登录用户反查所属机构，缺省回退为 1
        if (dto.getAgencyId() == null) {
            String currentUserId = RequestContext.getUserId();
            String currentAgencyId = "1";
            if (currentUserId != null) {
                // 登录态串统一走 IdUtils：解析失败按缺省机构回退，不再抛 NFE
                Long uid = IdUtils.parseOrNull(currentUserId);
                if (uid != null) {
                    UserDTO currentUser = userFeign.get(uid);
                    if (currentUser != null && currentUser.getOrgId() != null) {
                        currentAgencyId = String.valueOf(currentUser.getOrgId());
                    }
                }
            }
            dto.setAgencyId(currentAgencyId);
        }
        TransportLineDto resultDto = transportLineFeign.saveTransportLine(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新线路")
    @PutMapping("/transportLine/{id}")
    @SaCheckPermission("transport-line:update")
    public TransportLineVo updateTransportLine(@PathVariable(name = "id") String id, @RequestBody TransportLineVo vo) {
        vo.setId(id);
        TransportLineDto dto = new TransportLineDto();
        BeanUtils.copyProperties(vo, dto);
        if (vo.getAgency() != null) {
            dto.setAgencyId(vo.getAgency().getId());
        }
        if (vo.getStartAgency() != null) {
            dto.setStartAgencyId(vo.getStartAgency().getId());
        }
        if (vo.getEndAgency() != null) {
            dto.setEndAgencyId(vo.getEndAgency().getId());
        }
        if (vo.getTransportLineType() != null) {
            dto.setTransportLineTypeId(vo.getTransportLineType().getId());
        }
        TransportLineDto resultDto = transportLineFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取线路分页数据")
    @GetMapping("/transportLine/page")
    @SaCheckPermission("transport-line:list")
    public PageResponse<TransportLineVo> findTransportLineByPage(@RequestParam(name = "page") Integer page, @RequestParam(name = "pageSize") Integer pageSize, @RequestParam(name = "name", required = false) String name, @RequestParam(name = "transportLineTypeId", required = false) String transportLineTypeId, @RequestParam(name = "lineNumber", required = false) String lineNumber) {
        PageResponse<TransportLineDto> transportLineDtoPage = transportLineFeign.findByPage(page, pageSize, lineNumber, name, transportLineTypeId);
        //加工数据
        // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
        List<TransportLineDto> transportLineDtoList = ManagerRx.items(transportLineDtoPage);
        Set<Long> agencySet = new HashSet<>();
        Set<String> transportLineTypeSet = new HashSet<>();
        transportLineDtoList.forEach(dto -> {
            Long agencyId = IdUtils.parseOrNull(dto.getAgencyId());
            if (agencyId != null) {
                agencySet.add(agencyId);
            }
            Long startAgencyId = IdUtils.parseOrNull(dto.getStartAgencyId());
            if (startAgencyId != null) {
                agencySet.add(startAgencyId);
            }
            Long endAgencyId = IdUtils.parseOrNull(dto.getEndAgencyId());
            if (endAgencyId != null) {
                agencySet.add(endAgencyId);
            }
            if (dto.getTransportLineTypeId() != null) {
                transportLineTypeSet.add(dto.getTransportLineTypeId());
            }
        });
        CompletableFuture<Map> agencyFuture = ManagerXfCompletableFuture.agencyMapFuture(orgFeign, agencySet);
        CompletableFuture<Map> transportLineTypeFuture = ManagerXfCompletableFuture.transportLineTypeMapFuture(transportLineTypeFeign, transportLineTypeSet);
        CompletableFuture.allOf(agencyFuture, transportLineTypeFuture).join();
        List<TransportLineVo> transportLineVoList = transportLineDtoList.stream().map(dto -> {
            TransportLineVo vo = new TransportLineVo();
            BeanUtils.copyProperties(dto, vo);
            try {
                if (dto.getAgencyId() != null) {
                    vo.setAgency((AgencyVo) agencyFuture.get().get(dto.getAgencyId()));
                }
                if (dto.getStartAgencyId() != null) {
                    vo.setStartAgency((AgencyVo) agencyFuture.get().get(dto.getStartAgencyId()));
                }
                if (dto.getEndAgencyId() != null) {
                    vo.setEndAgency((AgencyVo) agencyFuture.get().get(dto.getEndAgencyId()));
                }
                if (dto.getTransportLineTypeId() != null) {
                    vo.setTransportLineType((TransportLineTypeVo) transportLineTypeFuture.get().get(dto.getTransportLineTypeId()));
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
            return vo;
        }).collect(Collectors.toList());
        return PageResponse.<TransportLineVo>builder().items(transportLineVoList).page(page).pagesize(pageSize)
                .pages(transportLineDtoPage != null ? transportLineDtoPage.getPages() : 0L)
                .counts(transportLineDtoPage != null ? transportLineDtoPage.getCounts() : 0L).build();
    }

    @Operation(summary = "获取线路详情")
    @GetMapping("/transportLine/{id}")
    @SaCheckPermission("transport-line:detail")
    public TransportLineVo findTransportLineById(@PathVariable(name = "id") String id) {
        TransportLineDto dto = transportLineFeign.fineById(id);
        TransportLineVo vo = new TransportLineVo();
        BeanUtils.copyProperties(dto, vo);
        //加工数据
        Set<Long> agencySet = new HashSet<>();
        List<CompletableFuture> futureList = new ArrayList<>();
        Long agencyId = IdUtils.parseOrNull(dto.getAgencyId());
        if (agencyId != null) {
            agencySet.add(agencyId);
        }
        Long startAgencyId = IdUtils.parseOrNull(dto.getStartAgencyId());
        if (startAgencyId != null) {
            agencySet.add(startAgencyId);
        }
        Long endAgencyId = IdUtils.parseOrNull(dto.getEndAgencyId());
        if (endAgencyId != null) {
            agencySet.add(endAgencyId);
        }
        if (agencySet != null && agencySet.size() > 0) {
            futureList.add(ManagerXfCompletableFuture.agencyMapFuture(orgFeign, agencySet));
        }
        if (dto.getTransportLineTypeId() != null) {
            futureList.add(ManagerXfCompletableFuture.transportLineTypeFuture(transportLineTypeFeign, dto.getTransportLineTypeId()));
        }
        CompletableFuture.allOf(futureList.toArray(new CompletableFuture[futureList.size()])).join();
        try {
            for (CompletableFuture future : futureList) {
                if (future.get() instanceof Map) {
                    Map<Long, AgencyVo> agencyMap = (Map<Long, AgencyVo>) future.get();
                    if (dto.getAgencyId() != null) {
                        vo.setAgency(agencyMap.get(dto.getAgencyId()));
                    }
                    if (dto.getStartAgencyId() != null) {
                        vo.setStartAgency(agencyMap.get(dto.getStartAgencyId()));
                    }
                    if (dto.getEndAgencyId() != null) {
                        vo.setEndAgency(agencyMap.get(dto.getEndAgencyId()));
                    }
                } else if (future.get() instanceof TransportLineTypeVo) {
                    vo.setTransportLineType((TransportLineTypeVo) future.get());
                }
            }
        } catch (Exception e) {
            // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
            log.error("操作异常", e);
        }
        return vo;
    }

    @Operation(summary = "删除线路")
    @DeleteMapping("/transportLine/{id}")
    @SaCheckPermission("transport-line:delete")
    public Result deleteTransportLine(@PathVariable(name = "id") String id) {
        // 关联校验：线路下存在车次时禁止删除；远程校验失败(null)时 fail-closed 拒绝删除
        List<TransportTripsDto> tripsList = transportTripsFeign.findAll(id, null);
        if (tripsList == null) {
            log.error("[线路] 关联校验远程调用失败，拒绝删除(安全兜底): id={}", id);
            return Result.error(500, "关联数据校验失败，请稍后重试");
        }
        if (!tripsList.isEmpty()) {
            log.warn("[线路] 线路[{}]下存在 {} 个车次，禁止删除", id, tripsList.size());
            return Result.error(400, "该线路下存在关联车次，无法删除");
        }
        transportLineFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "添加车次")
    @PostMapping("/transportLine/trips")
    @SaCheckPermission("transport-trips:create")
    public TransportTripsVo saveTransportTrips(@RequestBody TransportTripsVo vo) {
        TransportTripsDto dto = new TransportTripsDto();
        BeanUtils.copyProperties(vo, dto);
        //加工数据
        if (vo.getTransportLine() != null) {
            dto.setTransportLineId(vo.getTransportLine().getId());
        }
        TransportTripsDto resultDto = transportTripsFeign.save(dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "更新车次")
    @PutMapping("/transportLine/trips/{id}")
    @SaCheckPermission("transport-trips:update")
    public TransportTripsVo updateTransportTrips(@PathVariable(name = "id") String id, @RequestBody TransportTripsVo vo) {
        vo.setId(id);
        TransportTripsDto dto = new TransportTripsDto();
        BeanUtils.copyProperties(vo, dto);
        //加工数据
        if (vo.getTransportLine() != null) {
            dto.setTransportLineId(vo.getTransportLine().getId());
        }
        TransportTripsDto resultDto = transportTripsFeign.update(id, dto);
        BeanUtils.copyProperties(resultDto, vo);
        return vo;
    }

    @Operation(summary = "获取车次列表")
    @GetMapping("/transportLine/trips")
    @SaCheckPermission("transport-trips:list")
    public List<TransportTripsVo> findAllTransportLineTrips(@RequestParam(name = "transportLineId", required = false) String transportLineId) {
        List<TransportTripsDto> transportTripsDtoList = transportTripsFeign.findAll(transportLineId, null);
        if (transportTripsDtoList == null) {
            return new ArrayList<>(); // 远程调用失败(null)，返回空列表
        }
        //加工数据
        Set<String> userSet = new HashSet<>();
        Set<String> truckSet = new HashSet<>();
        Set<String> transportLineSet = new HashSet<>();
        //建立车次与车辆和司机索引
        Map<String, List<TransportTripsTruckDriverDto>> transportTripsTruckDriverDtoMap = new HashMap<>();
        transportTripsDtoList.forEach(dto -> {
            if (dto.getTransportLineId() != null) {
                transportLineSet.add(dto.getTransportLineId());
                //建立车次司机索引
                List<String> drivers = new ArrayList<>();
                //建立车次车辆索引
                List<String> trucks = new ArrayList<>();
                List<TransportTripsTruckDriverDto> transportTripsTruckDriverDtoList = transportTripsFeign.findAllTruckDriverTransportTrips(dto.getId(), null, null, null);
                if (transportTripsTruckDriverDtoList != null) {
                    transportTripsTruckDriverDtoMap.put(dto.getId(), transportTripsTruckDriverDtoList);
                    transportTripsTruckDriverDtoList.forEach(transportTripsTruckDriverDto -> {
                        if (StringUtils.isNotEmpty(transportTripsTruckDriverDto.getTruckId())) {
                            trucks.add(transportTripsTruckDriverDto.getTruckId());
                        }
                        if (StringUtils.isNotEmpty(transportTripsTruckDriverDto.getUserId())) {
                            drivers.add(transportTripsTruckDriverDto.getUserId());
                        }
                    });
                }
                userSet.addAll(drivers);
                truckSet.addAll(trucks);
            }
        });
        CompletableFuture<Map> transportLineFuture = ManagerXfCompletableFuture.transportLineMapFuture(transportLineFeign, transportLineSet, null, null);
        CompletableFuture<Map> userFuture = ManagerXfCompletableFuture.userMapFuture(userFeign, userSet, null, null, null);
        CompletableFuture<Map> truckFuture = ManagerXfCompletableFuture.truckMapFuture(truckFeign, truckSet, null);
        CompletableFuture.allOf(transportLineFuture, userFuture, truckFuture).join();
        return transportTripsDtoList.stream().map(dto -> {
            TransportTripsVo vo = new TransportTripsVo();
            BeanUtils.copyProperties(dto, vo);
            try {
                if (dto.getTransportLineId() != null) {
                    vo.setTransportLine((TransportLineVo) transportLineFuture.get().get(dto.getTransportLineId()));
                }
                if (transportTripsTruckDriverDtoMap.containsKey(dto.getId())) {
                    List<TransportTripsTruckDriverDto> transportTripsTruckDriverDtoList = transportTripsTruckDriverDtoMap.get(dto.getId());
                    List<TruckDriverVo> truckDriverVoList = new ArrayList<>();
                    for (TransportTripsTruckDriverDto transportTripsTruckDriverDto : transportTripsTruckDriverDtoList) {
                        TruckDriverVo truckDriverVo = new TruckDriverVo();
                        truckDriverVo.setTruck((TruckVo) truckFuture.get().get(transportTripsTruckDriverDto.getTruckId()));
                        if (StringUtils.isNotEmpty(transportTripsTruckDriverDto.getUserId())) {
                            TruckDriverDto driverDto = driverFeign.findOneDriver(transportTripsTruckDriverDto.getUserId());
                            if (driverDto != null) {
                                truckDriverVo.setDriver(ManagerBeanUtil.parseTruckDriverDto2Vo(driverDto, userFeign, fleetFeign, orgFeign));
                            }
                        }
                        if (truckDriverVo.getTruck() != null || truckDriverVo.getDriver() != null) {
                            truckDriverVoList.add(truckDriverVo);
                        }
                    }
                    vo.setTruckDrivers(truckDriverVoList);
                }
            } catch (Exception e) {
                // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
                log.error("操作异常", e);
            }
            vo.setPeriodName(Constant.TransportTripsPeriod.getEnumByPeriod(dto.getPeriod()) == null ? null : Constant.TransportTripsPeriod.getEnumByPeriod(dto.getPeriod()).getName());
            return vo;
        }).collect(Collectors.toList());
    }

    @Operation(summary = "获取车次详情")
    @GetMapping("/transportLine/trips/{id}")
    @SaCheckPermission("transport-trips:detail")
    public TransportTripsVo findTransportLineTripsById(@PathVariable(name = "id") String id) {
        TransportTripsDto dto = transportTripsFeign.fineById(id);
        TransportTripsVo vo = new TransportTripsVo();
        BeanUtils.copyProperties(dto, vo);
        //加工数据
        List<CompletableFuture> futureList = new ArrayList<>();
        CompletableFuture<TransportLineVo> transportLineFuture = null;
        if (dto.getTransportLineId() != null) {
            transportLineFuture = ManagerXfCompletableFuture.transportLineFuture(transportLineFeign, dto.getTransportLineId());
            futureList.add(transportLineFuture);
        }
        Set<String> userSet = new HashSet<>();
        Set<String> truckSet = new HashSet<>();
        List<TransportTripsTruckDriverDto> transportTripsTruckDriverDtoList = transportTripsFeign.findAllTruckDriverTransportTrips(id, null, null, null);
        if (transportTripsTruckDriverDtoList != null) {
            transportTripsTruckDriverDtoList.forEach(transportTripsTruckDriverDto -> {
                if (StringUtils.isNotEmpty(transportTripsTruckDriverDto.getTruckId())) {
                    truckSet.add(transportTripsTruckDriverDto.getTruckId());
                }
                if (StringUtils.isNotEmpty(transportTripsTruckDriverDto.getUserId())) {
                    userSet.add(transportTripsTruckDriverDto.getUserId());
                }
            });
        }
        CompletableFuture<Map> userFuture = ManagerXfCompletableFuture.userMapFuture(userFeign, userSet, null, null, null);
        futureList.add(userFuture);
        CompletableFuture<Map> truckFuture = ManagerXfCompletableFuture.truckMapFuture(truckFeign, truckSet, null);
        futureList.add(truckFuture);

        CompletableFuture.allOf(futureList.toArray(new CompletableFuture[futureList.size()])).join();
        List<TruckDriverVo> truckDriverVoList = new ArrayList<>();

        try {
            if (transportLineFuture != null) {
                vo.setTransportLine(transportLineFuture.get());
            }
            if (transportTripsTruckDriverDtoList != null) {
                for (TransportTripsTruckDriverDto transportTripsTruckDriverDto : transportTripsTruckDriverDtoList) {
                    TruckDriverVo truckDriverVo = new TruckDriverVo();
                    truckDriverVo.setTruck((TruckVo) truckFuture.get().get(transportTripsTruckDriverDto.getTruckId()));
                    if (StringUtils.isNotEmpty(transportTripsTruckDriverDto.getUserId())) {
                        TruckDriverDto driverDto = driverFeign.findOneDriver(transportTripsTruckDriverDto.getUserId());
                        if (driverDto != null) {
                            truckDriverVo.setDriver(ManagerBeanUtil.parseTruckDriverDto2Vo(driverDto, userFeign, fleetFeign, orgFeign));
                        }
                    }
                    if (truckDriverVo.getTruck() != null || truckDriverVo.getDriver() != null) {
                        truckDriverVoList.add(truckDriverVo);
                    }
                }
            }
            vo.setTruckDrivers(truckDriverVoList);
        } catch (Exception e) {
            // 说明：当前为弱关系处理（记录错误并继续），不影响主流程；如改为强关系可在 catch 后返回错误
            log.error("操作异常", e);
        }
        vo.setPeriodName(Constant.TransportTripsPeriod.getEnumByPeriod(dto.getPeriod()) == null ? null : Constant.TransportTripsPeriod.getEnumByPeriod(dto.getPeriod()).getName());
        return vo;
    }

    @Operation(summary = "删除车次")
    @DeleteMapping("/transportLine/trips/{id}")
    @SaCheckPermission("transport-trips:delete")
    public Result deleteTransportLineTrips(@PathVariable(name = "id") String id) {
        // 关联校验：车次已安排车辆/司机时禁止删除；远程校验失败(null)时 fail-closed 拒绝删除
        List<TransportTripsTruckDriverDto> refs = transportTripsFeign.findAllTruckDriverTransportTrips(id, null, null, null);
        if (refs == null) {
            log.error("[车次] 关联校验远程调用失败，拒绝删除(安全兜底): id={}", id);
            return Result.error(500, "关联数据校验失败，请稍后重试");
        }
        if (!refs.isEmpty()) {
            log.warn("[车次] 车次[{}]已安排 {} 组车辆/司机，禁止删除", id, refs.size());
            return Result.error(400, "该车次已安排车辆/司机，无法删除");
        }
        transportTripsFeign.disable(id);
        return Result.ok();
    }

    @Operation(summary = "车次-安排车辆和司机")
    @PostMapping("/transportLine/trips/{id}/truckDriver")
    @SaCheckPermission("transport-trips:create")
    public Result saveTransportTripsTruck(@PathVariable(name = "id") String id, @RequestBody List<TruckDriverVo> truckDriverVoList) {
        //保存车辆安排信息
        transportTripsFeign.batchSaveTruckDriver(id, truckDriverVoList.stream().map(truckDriverVo -> {
            TransportTripsTruckDriverDto dto = new TransportTripsTruckDriverDto();
            if (truckDriverVo.getTruck() != null) {
                dto.setTruckId(truckDriverVo.getTruck().getId());
            }
            if (truckDriverVo.getDriver() != null) {
                dto.setUserId(truckDriverVo.getDriver().getUserId());
            }
            return dto;
        }).collect(Collectors.toList()));
        return Result.ok();
    }

    @Operation(summary = "获取司机分页数据")
    @GetMapping("/driver/page")
    @SaCheckPermission("driver:list")
    public PageResponse<DriverVo> findDriverByPage(@RequestParam(name = "page") Integer page, @RequestParam(name = "pageSize") Integer pageSize, @RequestParam(name = "name", required = false) String name, @RequestParam(name = "username", required = false) String username, @RequestParam(name = "fleetId", required = false) String fleetId) {
        List<DriverVo> driverVoList = new ArrayList<>();
        Long total = 0L;
        Long pages = 0L;
        //判断是否存在车队id
        if (StringUtils.isNotEmpty(fleetId)) {
            //当车队id存在时，以tms truckDriver为主
            // 远程调用返回 PageResponse 可能为 null，统一通过 ManagerRx 安全取值，避免 NPE
            PageResponse<TruckDriverDto> truckDriverDtoPage = driverFeign.findByPage(page, pageSize, fleetId);
            List<TruckDriverDto> driverDtoList = ManagerRx.items(truckDriverDtoPage);
            total = truckDriverDtoPage != null ? truckDriverDtoPage.getCounts() : 0L;
            pages = truckDriverDtoPage != null ? truckDriverDtoPage.getPages() : 0L;
            // R-web-mgr-ctl-012：整页批量预取用户/组织/车队，替代逐行 userFeign.get / orgFeign.get / fleetFeign.fineById
            Map<Long, UserDTO> userMap = batchUsers(driverDtoList.stream()
                    .map(dto -> IdUtils.parseOrNull(dto.getUserId()))
                    .filter(Objects::nonNull).distinct().toList());
            Map<Long, OrgDTO> orgMap = batchOrgs(userMap.values().stream()
                    .map(UserDTO::getOrgId).filter(Objects::nonNull).distinct().toList());
            Map<String, FleetDto> fleetMap = batchFleets(driverDtoList.stream()
                    .map(TruckDriverDto::getFleetId)
                    .filter(StringUtils::isNotEmpty).distinct().toList());
            for (TruckDriverDto driverDto : driverDtoList) {
                Long userId = IdUtils.parseOrNull(driverDto.getUserId());
                UserDTO driverUser = userId == null ? null : userMap.get(userId);
                if (driverUser == null) {
                    continue;
                }
                DriverVo driverVo = new DriverVo();
                BeanUtils.copyProperties(ManagerBeanUtil.parseUser2Vo(driverUser, null, null), driverVo);
                driverVo.setUserId(driverDto.getUserId());
                OrgDTO org = orgMap.get(driverUser.getOrgId());
                if (org != null) {
                    driverVo.setAgency(ManagerBeanUtil.parseOrg2SimpleVo(org));
                }
                FleetDto fleetDto = fleetMap.get(driverDto.getFleetId());
                if (fleetDto != null) {
                    FleetVo fleetVo = new FleetVo();
                    BeanUtils.copyProperties(fleetDto, fleetVo);
                    driverVo.setFleet(fleetVo);
                }
                driverVoList.add(driverVo);
            }
        } else {
            //否则以权限系统用户表为主
            PageResponse<UserDTO> result = userFeign.page(page.longValue(), pageSize.longValue(), null, StaticStation.DRIVER_ID, name, username, null);
            if (result != null) {
                List<UserDTO> records = ManagerRx.items(result);
                if (!records.isEmpty()) {
                    total = result.getCounts();
                    pages = result.getPages();
                    List<String> userIds = records.stream().map(user -> String.valueOf(user.getId())).collect(Collectors.toList());
                    List<TruckDriverDto> allDrivers = driverFeign.findAllDriver(userIds, null);
                    Map<String, TruckDriverDto> driverDtoMap = allDrivers == null
                            ? new HashMap<>()
                            : allDrivers.stream().collect(Collectors.toMap(TruckDriverDto::getUserId, dto -> dto, (v1, v2) -> v1));
                    // R-web-mgr-ctl-012：整页批量预取组织/车队，替代逐行 orgFeign.get / fleetFeign.fineById
                    Map<Long, OrgDTO> orgMap = batchOrgs(records.stream()
                            .map(UserDTO::getOrgId).filter(Objects::nonNull).distinct().toList());
                    Map<String, FleetDto> fleetMap = batchFleets(allDrivers == null ? Collections.emptyList()
                            : allDrivers.stream().map(TruckDriverDto::getFleetId)
                                    .filter(StringUtils::isNotEmpty).distinct().toList());
                    records.forEach(user -> {
                        DriverVo driverVo = new DriverVo();
                        BeanUtils.copyProperties(ManagerBeanUtil.parseUser2Vo(user, null, null), driverVo);
                        OrgDTO org = orgMap.get(user.getOrgId());
                        if (org != null) {
                            driverVo.setAgency(ManagerBeanUtil.parseOrg2SimpleVo(org));
                        }
                        TruckDriverDto driverDto = driverDtoMap.get(String.valueOf(user.getId()));
                        if (driverDto != null) {
                            BeanUtils.copyProperties(driverDto, driverVo);
                            //处理所属车队
                            FleetDto fleetDto = fleetMap.get(driverDto.getFleetId());
                            if (fleetDto != null) {
                                FleetVo fleetVo = new FleetVo();
                                BeanUtils.copyProperties(fleetDto, fleetVo);
                                driverVo.setFleet(fleetVo);
                            }
                        }
                        driverVoList.add(driverVo);
                    });
                }
            }
        }
        //实现获取车辆线路等信息
        // R-web-mgr-ctl-012：先整页批量预取（关系按司机逐个查，班次/线路/车辆各一次 IN 查询），
        // 再内存组装；原实现对每个司机每行再发 3 次 RPC，分页越大越慢
        // R-web-mgr-ctl-012 收尾：整页司机的绑定关系一次 IN 查询 + 内存分组，替代每司机一次 RPC
        Set<Long> relDriverIds = driverVoList.stream()
                .map(vo -> IdUtils.parseOrNull(vo.getUserId()))
                .filter(Objects::nonNull).distinct().collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, List<TransportTripsTruckDriverDto>> relMap = new HashMap<>();
        if (!relDriverIds.isEmpty()) {
            List<String> relDriverIdStrs = relDriverIds.stream().map(String::valueOf).toList();
            List<TransportTripsTruckDriverDto> allRels =
                    transportTripsFeign.findAllTruckDriverTransportTrips(null, null, null, relDriverIdStrs);
            if (allRels != null) {
                allRels.forEach(rel -> relMap.computeIfAbsent(rel.getUserId(), k -> new ArrayList<>()).add(rel));
            }
        }
        Set<String> tripsIds = relMap.values().stream().flatMap(List::stream)
                .map(TransportTripsTruckDriverDto::getTransportTripsId)
                .filter(StringUtils::isNotEmpty).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, TransportTripsDto> tripsMap = batchTrips(tripsIds);
        Set<String> lineIds = tripsMap.values().stream().map(TransportTripsDto::getTransportLineId)
                .filter(StringUtils::isNotEmpty).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, TransportLineDto> linesMap = batchLines(lineIds);
        Set<String> truckIds = relMap.values().stream().flatMap(List::stream)
                .map(TransportTripsTruckDriverDto::getTruckId)
                .filter(StringUtils::isNotEmpty).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, TruckDto> trucksMap = batchTrucks(truckIds);

        driverVoList.forEach(driverVo -> {
            List<TruckDriverVo> voList = new ArrayList<>();
            List<TransportTripsTruckDriverDto> rels = relMap.get(driverVo.getUserId());
            if (rels == null || rels.isEmpty()) {
                return; // 无绑定关系（远程调用失败或未绑定，均跳过该司机）
            }
            rels.forEach(rel -> {
                TransportTripsDto transportTripsDto = tripsMap.get(rel.getTransportTripsId());
                if (transportTripsDto != null && StringUtils.isNotEmpty(transportTripsDto.getTransportLineId())) {
                    TransportLineDto transportLineDto = linesMap.get(transportTripsDto.getTransportLineId());
                    if (transportLineDto != null) {
                        TruckDriverVo vo = new TruckDriverVo();
                        TransportTripsVo transportTripsVo = new TransportTripsVo();
                        BeanUtils.copyProperties(transportTripsDto, transportTripsVo);
                        TransportLineVo transportLineVo = new TransportLineVo();
                        BeanUtils.copyProperties(transportLineDto, transportLineVo);
                        vo.setTransportTrips(transportTripsVo);
                        vo.setTransportLine(transportLineVo);
                        TruckVo truckVo = new TruckVo();
                        TruckDto truckDto = trucksMap.get(rel.getTruckId());
                        if (truckDto != null) {
                            BeanUtils.copyProperties(truckDto, truckVo);
                            vo.setTruck(truckVo);
                        }
                        voList.add(vo);
                    }
                }
            });
            if (voList.size() > 0) {
                driverVo.setTruck(voList.get(0).getTruck());
                driverVo.setTransportLine(voList.get(0).getTransportLine());
                driverVo.setTruckTransportTrip(voList.get(0).getTransportTrips());
                driverVo.setTruckTransportLine(voList.get(0).getTransportLine());
            }
        });
        return PageResponse.<DriverVo>builder().items(driverVoList).page(page).pagesize(pageSize).counts(total).pages(pages).build();
    }

    // ==================== R-web-mgr-ctl-012：分页富化批量预取（替代逐行 RPC）====================

    /** 批量取用户：一次 /internal/user/list 替代逐行 get；入参为空返回空 Map */
    private Map<Long, UserDTO> batchUsers(Collection<Long> userIds) {
        List<Long> ids = userIds == null ? Collections.emptyList()
                : userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        List<UserDTO> users = userFeign.list(ids, null, null, null);
        if (users == null || users.isEmpty()) {
            return new HashMap<>();
        }
        Map<Long, UserDTO> map = new HashMap<>(users.size());
        users.forEach(user -> map.put(user.getId(), user));
        return map;
    }

    /** 批量取组织：一次 /internal/org/list 替代逐行 get */
    private Map<Long, OrgDTO> batchOrgs(Collection<Long> orgIds) {
        List<Long> ids = orgIds == null ? Collections.emptyList()
                : orgIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        List<OrgDTO> orgs = orgFeign.list(null, ids, null, null, null);
        if (orgs == null || orgs.isEmpty()) {
            return new HashMap<>();
        }
        Map<Long, OrgDTO> map = new HashMap<>(orgs.size());
        orgs.forEach(org -> map.put(org.getId(), org));
        return map;
    }

    /** 批量取车队 */
    private Map<String, FleetDto> batchFleets(Collection<String> fleetIds) {
        List<String> ids = fleetIds == null ? Collections.emptyList()
                : fleetIds.stream().filter(StringUtils::isNotEmpty).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        List<FleetDto> fleets = fleetFeign.findAll(ids, null);
        if (fleets == null || fleets.isEmpty()) {
            return new HashMap<>();
        }
        Map<String, FleetDto> map = new HashMap<>(fleets.size());
        fleets.forEach(fleet -> map.put(fleet.getId(), fleet));
        return map;
    }

    /** 批量取班次 */
    private Map<String, TransportTripsDto> batchTrips(Collection<String> tripsIds) {
        List<String> ids = tripsIds == null ? Collections.emptyList()
                : tripsIds.stream().filter(StringUtils::isNotEmpty).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        List<TransportTripsDto> list = transportTripsFeign.findAll(null, ids);
        if (list == null || list.isEmpty()) {
            return new HashMap<>();
        }
        Map<String, TransportTripsDto> map = new HashMap<>(list.size());
        list.forEach(trips -> map.put(trips.getId(), trips));
        return map;
    }

    /** 批量取线路 */
    private Map<String, TransportLineDto> batchLines(Collection<String> lineIds) {
        List<String> ids = lineIds == null ? Collections.emptyList()
                : lineIds.stream().filter(StringUtils::isNotEmpty).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        List<TransportLineDto> list = transportLineFeign.findAll(ids, null, null);
        if (list == null || list.isEmpty()) {
            return new HashMap<>();
        }
        Map<String, TransportLineDto> map = new HashMap<>(list.size());
        list.forEach(line -> map.put(line.getId(), line));
        return map;
    }

    /** 批量取车辆 */
    private Map<String, TruckDto> batchTrucks(Collection<String> truckIds) {
        List<String> ids = truckIds == null ? Collections.emptyList()
                : truckIds.stream().filter(StringUtils::isNotEmpty).distinct().toList();
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        List<TruckDto> list = truckFeign.findAll(ids, null);
        if (list == null || list.isEmpty()) {
            return new HashMap<>();
        }
        Map<String, TruckDto> map = new HashMap<>(list.size());
        list.forEach(truck -> map.put(truck.getId(), truck));
        return map;
    }

    @Operation(summary = "获取司机基本信息详情")
    @GetMapping("/driver/{id}")
    @SaCheckPermission("driver:detail")
    public DriverVo findDriverById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long driverId = IdUtils.parseOrNull(id);
        if (driverId == null) {
            throw new XfException("司机ID不合法", 400);
        }
        DriverVo vo = new DriverVo();
        // 远程调用直接返回 UserDTO，可能为 null，判空避免 NPE
        UserDTO driverUser = userFeign.get(driverId);
        if (driverUser != null) {
            BeanUtils.copyProperties(ManagerBeanUtil.parseUser2Vo(driverUser, null, null), vo);
            if (driverUser.getOrgId() != null) {
                // 远程调用直接返回 OrgDTO，可能为 null，判空避免 NPE
                OrgDTO driverOrg = orgFeign.get(driverUser.getOrgId());
                if (driverOrg != null) {
                    vo.setAgency(ManagerBeanUtil.parseOrg2SimpleVo(driverOrg));
                }
            }

            TruckDriverDto driverDto = driverFeign.findOneDriver(id);
            if (driverDto != null) {
                BeanUtils.copyProperties(driverDto, vo);
                if (driverDto.getFleetId() != null) {
                    FleetDto fleetDto = fleetFeign.fineById(driverDto.getFleetId());
                    FleetVo fleetVo = new FleetVo();
                    BeanUtils.copyProperties(fleetDto, fleetVo);
                    vo.setFleet(fleetVo);
                }
            }
        }
        return vo;
    }

    @Operation(summary = "保存司机信息")
    @PutMapping("/driver/{id}")
    @SaCheckPermission("driver:update")
    public DriverVo saveDriver(@PathVariable(name = "id") String id, @RequestBody DriverVo vo) {
        TruckDriverDto driverDto = driverFeign.findOneDriver(id);
        if (driverDto == null) {
            driverDto = new TruckDriverDto();
        }
        driverDto.setUserId(id);
        if (vo.getFleet() != null) {
            driverDto.setFleetId(vo.getFleet().getId());
        }
        driverDto.setAge(vo.getAge());
        driverFeign.saveDriver(driverDto);
        return vo;
    }

    /**
     * 新增司机：先建登录账号（岗位=司机），再建司机档案。
     *
     * <p>角色不在建号时写死（避免硬编码角色 ID）：如需司机端权限，到「用户管理」为本账号分配“司机”角色。</p>
     */
    @Operation(summary = "新增司机（建账号 + 档案）")
    @PostMapping("/driver")
    @SaCheckPermission("driver:create")
    public DriverVo createDriver(@RequestBody DriverCreateVo vo) {
        if (StringUtils.isEmpty(vo.getAccount()) || StringUtils.isEmpty(vo.getName())) {
            throw new XfException("登录账号与司机姓名不能为空", 400);
        }
        UserCreateDto userDto = new UserCreateDto();
        userDto.setAccount(vo.getAccount().trim());
        userDto.setName(vo.getName().trim());
        userDto.setMobile(vo.getMobile());
        userDto.setStationId(StaticStation.DRIVER_ID);
        // internal 建号无 token-session，租户必须由本端按当前登录态带下去
        Object tenantId = StpUtil.getTokenSession().get("tenantId");
        // 会话值统一走 IdUtils：缺失或不可解析都按「无法确定租户」处理，不抛 NFE
        Long tenantIdValue = IdUtils.parseOrNull(tenantId);
        if (tenantIdValue == null) {
            throw new XfException("无法确定当前租户，请重新登录后再新增司机", 400);
        }
        userDto.setTenantId(tenantIdValue);
        Long userId = userFeign.create(userDto);

        TruckDriverDto driverDto = new TruckDriverDto();
        driverDto.setUserId(String.valueOf(userId));
        driverDto.setFleetId(vo.getFleetId());
        driverDto.setAge(vo.getAge());
        TruckDriverDto saved = driverFeign.saveDriver(driverDto);

        DriverVo result = new DriverVo();
        BeanUtils.copyProperties(saved, result);
        result.setUserId(String.valueOf(userId));
        result.setName(vo.getName().trim());
        result.setMobile(vo.getMobile());
        return result;
    }

    /**
     * 删除司机：档案逻辑删（已被车次安排引用则拒绝）+ 账号软删。
     *
     * <p>两步非事务：档案删除成功而账号删除失败时，可重试删除（档案已不存在会提示，账号仍会被清理）。</p>
     */
    @Operation(summary = "删除司机（档案逻辑删 + 账号软删）")
    @DeleteMapping("/driver/{id}")
    @SaCheckPermission("driver:delete")
    public void removeDriver(@PathVariable(name = "id") String id) {
        Result removed = driverFeign.removeDriver(id);
        if (removed == null || !Integer.valueOf(0).equals(removed.get("code"))) {
            String msg = removed == null ? "司机档案删除失败" : String.valueOf(removed.get("msg"));
            throw new XfException(msg, 400);
        }
        userFeign.delete(id);
    }

    @Operation(summary = "获取司机车辆安排")
    @GetMapping("/driver/{id}/truck")
    @SaCheckPermission("driver:detail")
    public List<TruckDriverVo> findDriverTruckById(@PathVariable(name = "id") String id) {
        List<TruckDriverVo> voList = new ArrayList<>();
        List<TransportTripsTruckDriverDto> tripsTruckDriverList = transportTripsFeign.findAllTruckDriverTransportTrips(null, null, id, null);
        if (tripsTruckDriverList == null) {
            return voList; // 远程调用失败(null)，返回空列表
        }
        tripsTruckDriverList.forEach(transportTripsTruckDriverDto -> {
            TransportTripsDto transportTripsDto = transportTripsFeign.fineById(transportTripsTruckDriverDto.getTransportTripsId());
            if (transportTripsDto != null) {
                TransportLineDto transportLineDto = transportLineFeign.fineById(transportTripsDto.getTransportLineId());
                if (transportLineDto != null) {
                    TruckDriverVo vo = new TruckDriverVo();
                    TransportTripsVo transportTripsVo = new TransportTripsVo();
                    BeanUtils.copyProperties(transportTripsDto, transportTripsVo);
                    TransportLineVo transportLineVo = new TransportLineVo();
                    BeanUtils.copyProperties(transportLineDto, transportLineVo);
                    vo.setTransportTrips(transportTripsVo);
                    vo.setTransportLine(transportLineVo);
                    TruckVo truckVo = new TruckVo();
                    TruckDto truckDto = truckFeign.fineById(transportTripsTruckDriverDto.getTruckId());
                    if (truckDto != null) {
                        BeanUtils.copyProperties(truckDto, truckVo);
                        vo.setTruck(truckVo);
                    }
                    voList.add(vo);
                }
            }
        });
        return voList;
    }

    @Operation(summary = "保存司机驾驶证信息")
    @PostMapping("/driverLicense")
    @SaCheckPermission("driver-license:create")
    public DriverLicenseVo saveDriverLicense(@RequestBody DriverLicenseVo vo) {
        TruckDriverLicenseDto dto = new TruckDriverLicenseDto();
        BeanUtils.copyProperties(vo, dto);
        // 证件号仍为脱敏形态（用户未查看明文直接保存）→ 视为未提供，不覆盖库中值（CMP-01③ 保护）
        if (SensitiveMasker.isMasked(dto.getLicenseNumber())) {
            dto.setLicenseNumber(null);
        }
        if (SensitiveMasker.isMasked(dto.getQualificationCertificate())) {
            dto.setQualificationCertificate(null);
        }
        if (StringUtils.isNotEmpty(vo.getInitialCertificateDate())) {
            dto.setInitialCertificateDate(parseDateParam(vo.getInitialCertificateDate(), "初次领证日期"));
        }
        driverFeign.saveDriverLicense(dto);
        BeanUtils.copyProperties(dto, vo);
        maskDriverLicenseVo(vo);
        return vo;
    }

    @Operation(summary = "获取司机驾驶证信息")
    @GetMapping("/driverLicense/{id}")
    @SaCheckPermission("driver-license:detail")
    public DriverLicenseVo findDriverLicenseById(@PathVariable(name = "id") String id) {
        return maskDriverLicenseVo(loadDriverLicenseVo(id));
    }

    @Operation(summary = "查看司机驾驶证/从业资格证号明文（敏感操作，独立权限+审计）")
    @GetMapping("/driverLicense/{id}/plaintext")
    @SaCheckPermission("driver-license:reveal")
    public Result revealDriverLicense(@PathVariable(name = "id") String id) {
        return Result.ok().put("data", loadDriverLicenseVo(id));
    }

    /**
     * 司机驾驶证明文加载（详情脱敏与明文查看共用同一数据源）。
     */
    private DriverLicenseVo loadDriverLicenseVo(String id) {
        TruckDriverLicenseDto dto = driverFeign.findOneDriverLicense(id);
        DriverLicenseVo vo = new DriverLicenseVo();
        if (dto != null) {
            BeanUtils.copyProperties(dto, vo);
            if (dto.getInitialCertificateDate() != null) {
                vo.setInitialCertificateDate(dto.getInitialCertificateDate().format(DateTimeFormatter.ISO_LOCAL_DATE));
            }
        }
        if (StringUtils.isEmpty(vo.getUserId())) {
            vo.setUserId(id);
        }
        return vo;
    }

    /** 司机证件号展示脱敏（CMP-01③）：驾驶证号 / 从业资格证号 */
    private DriverLicenseVo maskDriverLicenseVo(DriverLicenseVo vo) {
        vo.setLicenseNumber(SensitiveMasker.maskCertNo(vo.getLicenseNumber()));
        vo.setQualificationCertificate(SensitiveMasker.maskCertNo(vo.getQualificationCertificate()));
        return vo;
    }


}
