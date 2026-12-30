package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.OrgTreeDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.RoleFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.util.ManagerRx;
import com.itxinfei.logistics.vo.base.AreaSimpleVo;
import com.itxinfei.logistics.vo.base.angency.AgencyScopeVo;
import com.itxinfei.logistics.vo.base.angency.AgencySimpleVo;
import com.itxinfei.logistics.vo.base.angency.AgencyVo;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("agency")
@Tag(name = "组织管理")
@Slf4j
public class ManagerAgencyController {
    // 地理服务客户端（批3 收敛，替代 EntCoordSyncJob 静态 HTTP 调用）
    @Autowired
    private GeoClient geoClient;
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private AreaFeign areaFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private RoleFeign roleFeign;
    @Autowired
    private AgencyScopeFeign agencyScopeFeign;

    @Operation(summary = "获取树状机构信息")
    @GetMapping("/tree")
    public List<AgencySimpleVo> treeAgency() {
        List<AgencySimpleVo> resultList = new ArrayList<>();

        List<OrgTreeDTO> tree = orgFeign.tree(null, true);
        if (tree != null && tree.size() > 0) {
            resultList.addAll(tree.stream().map(orgTreeDTO -> {
                AgencySimpleVo simpleVo = ManagerBeanUtil.parseOrg2SimpleVo(orgTreeDTO);
                simpleVo.setSubAgencies(getNode(orgTreeDTO.getChildren()));
                return simpleVo;
            }).collect(Collectors.toList()));
        }
        return resultList;
    }

    @Operation(summary = "获取机构详情")
    @GetMapping("/{id}")
    public AgencyVo findAgencyById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long orgId = IdUtils.parseOrNull(id);
        if (orgId == null) {
            throw new XfException("机构ID不合法", 400);
        }
        // 远程调用可能返回 null，直接判空，避免 NPE
        OrgDTO org = orgFeign.get(orgId);
        if (org != null) {
            return ManagerBeanUtil.parseOrg2Vo(org, orgFeign, areaFeign);
        }
        return null;
    }

    @Operation(summary = "获取员工详情")
    @GetMapping("/user/{id}")
    public SysUserVo findById(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long userId = IdUtils.parseOrNull(id);
        if (userId == null) {
            throw new XfException("用户ID不合法", 400);
        }
        // 远程调用可能返回 null，直接判空，避免 NPE
        UserDTO user = userFeign.get(userId);
        SysUserVo vo = null;
        if (user != null) {
            vo = ManagerBeanUtil.parseUser2Vo(user, roleFeign, orgFeign);
        }
        return vo;
    }

    @Operation(summary = "获取员工分页数据")
    @GetMapping("/user/page")
    public PageResponse<SysUserVo> findUserByPage(@RequestParam(name = "page") Integer page,
                                                  @RequestParam(name = "pageSize") Integer pageSize,
                                                  @RequestParam(name = "agencyId", required = false) String agencyId) {
        // 外部串统一走 IdUtils：非空但非法时 400，避免 Long.valueOf 抛异常落成 500
        Long orgId = null;
        if (StringUtils.isNotEmpty(agencyId)) {
            orgId = IdUtils.parseOrNull(agencyId);
            if (orgId == null) {
                throw new XfException("机构ID不合法", 400);
            }
        }
        PageResponse<UserDTO> userPage = userFeign.page(page.longValue(), pageSize.longValue(), orgId, null, null, null, null);
        if (userPage != null) {
            //处理对象转换：items 可能为 null，统一通过 ManagerRx 安全取值
            List<SysUserVo> voList = ManagerRx.items(userPage).stream().map(user -> ManagerBeanUtil.parseUser2Vo(user, roleFeign, orgFeign)).collect(Collectors.toList());
            return PageResponse.<SysUserVo>builder().items(voList).page(page).pagesize(pageSize).counts(userPage.getCounts()).pages(userPage.getPages()).build();
        }
        return PageResponse.<SysUserVo>builder().items(new ArrayList<>()).page(page).pagesize(pageSize).counts(0L).pages(0L).build();
    }

    /**
     * 视野内机构围栏（电子围栏可视化，bbox 粗筛；四参数全空＝全部）。
     *
     * <p>权限沿用既有「机构范围保存」按钮码 sys:org:update（与菜单 25601 同码），
     * 不新增 scope:* 独立权限码——现状 ScopeController 本就登录态放行，收敛在 BFF 侧。</p>
     */
    @Operation(summary = "查询视野内机构围栏")
    @GetMapping("/scope/bounds")
    @SaCheckPermission("sys:org:update")
    public List<AgencyScopeDto> findAgencyScopeInBounds(
            @RequestParam(name = "minLng", required = false) Double minLng,
            @RequestParam(name = "minLat", required = false) Double minLat,
            @RequestParam(name = "maxLng", required = false) Double maxLng,
            @RequestParam(name = "maxLat", required = false) Double maxLat) {
        // 远程调用可能返回 null，统一走 ManagerRx 安全取值
        return ManagerRx.list(agencyScopeFeign.findAgencyScopeInBounds(minLng, minLat, maxLng, maxLat));
    }

    @Operation(summary = "保存机构业务范围")
    @PostMapping("/scope")
    @SaCheckPermission("sys:org:update")
    public Result saveScope(@RequestBody AgencyScopeVo vo) {
        //验证和处理范围和区域信息（空数组＝清空该机构范围，符合全量覆盖口径）
        Result result = validateParam(vo);
        if (!"0".equals(result.get("code").toString())) {
            return result;
        }
        String agencyId = vo.getAgency().getId();
        // 先取旧范围：删除后若保存失败则回滚，避免「旧的删了、新的没存上」
        List<AgencyScopeDto> oldList = agencyScopeFeign.findAllAgencyScope(null, agencyId, null, null);
        try {
            //保存前先清理一遍
            AgencyScopeDto deleteDto = new AgencyScopeDto();
            deleteDto.setAgencyId(agencyId);
            agencyScopeFeign.deleteAgencyScope(deleteDto);

            //保存数据
            List<AgencyScopeDto> saveList = vo.getAreas().stream().map(areaVo -> {
                AgencyScopeDto dto = new AgencyScopeDto();
                dto.setAreaId(areaVo.getId());
                dto.setAgencyId(agencyId);
                dto.setMutiPoints(areaVo.getMutiPoints());
                return dto;
            }).collect(Collectors.toList());
            if (!saveList.isEmpty()) {
                agencyScopeFeign.batchSaveAgencyScope(saveList);
            }
        } catch (Exception e) {
            // 回滚旧范围（best-effort）
            if (oldList != null && !oldList.isEmpty()) {
                try {
                    agencyScopeFeign.batchSaveAgencyScope(oldList);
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
    private Result validateParam(AgencyScopeVo vo) {
        List<AreaSimpleVo> areas = vo.getAreas();
        if (areas == null) {
            return Result.error(5000, "范围信息为空");
        }
        // 空数组＝清空，放行由保存分支只执行删除
        for (AreaSimpleVo areaSimpleVo : areas) {
            Result filled = fillOneArea(areaSimpleVo, "一个机构作业范围必须在一个区域内");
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

    @Operation(summary = "获取机构业务范围")
    @GetMapping("/{id}/scope")
    public AgencyScopeVo findAllAgencyScope(@PathVariable(name = "id") String id) {
        // 外部串统一走 IdUtils：非法 ID 直接 400，避免 Long.valueOf 抛异常落成 500
        Long agencyId = IdUtils.parseOrNull(id);
        if (agencyId == null) {
            throw new XfException("机构ID不合法", 400);
        }
        // 远程调用可能返回 null，直接判空，避免 NPE
        OrgDTO org = orgFeign.get(agencyId);
        if (org != null) {
            List<AgencyScopeDto> agencyScopeDtoList = null;
            if (org.getOrgType() != null) {
                if (org.getOrgType() == OrgType.BUSINESS_HALL.getType()) {
                    //当前机构为网点
                    agencyScopeDtoList = getAgencyScopes(id, null);
                } else if (org.getOrgType() == OrgType.SECONDARY_TRANSFER_CENTER.getType()) {
                    //当前机构为二级转运中心
                    List<String> agencyIds = getOrgIds(agencyId, null).stream().map(item -> String.valueOf(item)).collect(Collectors.toList());
                    agencyScopeDtoList = getAgencyScopes(null, agencyIds);
                } else if (org.getOrgType() == OrgType.TOP_TRANSFER_CENTER.getType()) {
                    //当前机构为一级转运中心
                    List<Long> parentIds = getOrgIds(agencyId, null);
                    if (parentIds.size() > 0) {
                        List<String> agencyIds = getOrgIds(null, parentIds).stream().map(item -> String.valueOf(item)).collect(Collectors.toList());
                        agencyScopeDtoList = getAgencyScopes(null, agencyIds);
                    }
                } else if (org.getOrgType() == OrgType.BRANCH_OFFICE.getType()) {
                    //当前机构为分公司
                    List<Long> firstLevels = getOrgIds(agencyId, null);
                    if (firstLevels.size() > 0) {
                        List<Long> secondLevels = getOrgIds(null, firstLevels);
                        if (secondLevels.size() > 0) {
                            List<String> agencyIds = getOrgIds(null, secondLevels).stream().map(item -> String.valueOf(item)).collect(Collectors.toList());
                            agencyScopeDtoList = getAgencyScopes(null, agencyIds);
                        }
                    }
                }
            }
            //处理返回信息
            AgencyScopeVo vo = new AgencyScopeVo();
            AgencyVo agencyVo = ManagerBeanUtil.parseOrg2Vo(org, orgFeign, areaFeign);
            vo.setAgency(agencyVo);
            List<AreaSimpleVo> areas = new ArrayList<>();
            if (agencyScopeDtoList != null) {
                // 列表项统一走 IdUtils：非法 areaId 跳过，不抛 NFE
                List<Long> areaIds = agencyScopeDtoList.stream().map(dto -> IdUtils.parseOrNull(dto.getAreaId())).filter(java.util.Objects::nonNull).collect(Collectors.toList());
                if (areaIds.size() > 0) {
                    List<AreaDTO> areaList = areaFeign.findAll(null, areaIds);
                    if (areaList != null) {
                        areas.addAll(areaList.stream().map(ManagerBeanUtil::parseArea2Vo).collect(Collectors.toList()));
                    }
                }
            }
            vo.setAreas(addMutiPoints(areas, agencyScopeDtoList));
            return vo;
        }
        return null;
    }

    /**
     * 返回结果中添加区域内的作业范围
     *
     * @param areas
     * @param agencyScopeDtoList
     * @return
     */
    private List<AreaSimpleVo> addMutiPoints(List<AreaSimpleVo> areas, List<AgencyScopeDto> agencyScopeDtoList) {
        for (AreaSimpleVo areaSimpleVo : areas) {
            for (AgencyScopeDto agencyScopeDto : agencyScopeDtoList) {
                if (agencyScopeDto.getAreaId().equals(areaSimpleVo.getId())){
                    areaSimpleVo.setMutiPoints(agencyScopeDto.getMutiPoints());
                }
            }
        }
        return areas;
    }

    /**
     * 获取子级组织id列表
     *
     * @param id  组织id
     * @param ids 组织id列表
     * @return 子级组织id列表
     */
    private List<Long> getOrgIds(Long id, List<Long> ids) {
        List<OrgDTO> list = orgFeign.list(null, null, null, id, ids);
        if (list != null && list.size() > 0) {
            return list.stream().map(OrgDTO::getId).collect(Collectors.toList());
        }
        return new ArrayList<>();
    }

    private List<AgencyScopeDto> getAgencyScopes(String id, List<String> ids) {
        boolean idOk = StringUtils.isNotEmpty(id) && !id.equals("0");
        boolean idsOk = ids != null && ids.size() > 0;
        if (idOk || idsOk) {
            return agencyScopeFeign.findAllAgencyScope(null, id, ids, null);
        }
        return new ArrayList<>();
    }

    /**
     * 递归获取组织树
     *
     * @param dtoList
     * @return
     */
    private List<AgencySimpleVo> getNode(List<OrgTreeDTO> dtoList) {
        List<AgencySimpleVo> list = new ArrayList<>();
        if (dtoList != null && dtoList.size() > 0) {
            for (int i = 0; i < dtoList.size(); i++) {
                AgencySimpleVo vo = ManagerBeanUtil.parseOrg2SimpleVo(dtoList.get(i));
                vo.setSubAgencies(getNode(dtoList.get(i).getChildren()));
                list.add(vo);
            }
        }
        return list;
    }
}
