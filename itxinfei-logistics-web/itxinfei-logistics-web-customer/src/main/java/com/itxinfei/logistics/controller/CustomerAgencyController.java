package com.itxinfei.logistics.controller;


import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.org.OrgType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.future.CustomerXfCompletableFuture;
import com.itxinfei.logistics.util.CustomerRx;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.log4j.Log4j2;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * <p>
 * 网点  前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-3-30
 */
@Log4j2
@Tag(name = "网点自寄")
@RestController
@RequestMapping("agency")
public class CustomerAgencyController {

    private final OrgFeign orgFeign;

    private final AreaFeign areaFeign;

    public CustomerAgencyController(OrgFeign orgFeign, AreaFeign areaFeign) {
        this.orgFeign = orgFeign;
        this.areaFeign = areaFeign;
    }

    /**
     * 分页查询
     *
     * @param page
     * @param pagesize
     * @return
     */
    @SneakyThrows
    @Operation(summary = "网点自寄分页")
    @GetMapping("page")
    public Result page(Integer page, Integer pagesize, Long cityId, String keyword, String latitude, String longitude) {

        // D-05 分页规范化（《12》§8.4）：page>=1、pageSize<=500，非法入参回退默认，不再原样透传
        int[] pp = PageQuery.normalize(page, pagesize);
        page = pp[0];
        pagesize = pp[1];

        // 远程调用返回 PageResponse<OrgDTO>，可能为 null；统一通过 CustomerRx 取 items，避免 NPE
        PageResponse<OrgDTO> pageResult = orgFeign.pageLike(pagesize, page, keyword, cityId, latitude, longitude);
        List<OrgDTO> records = CustomerRx.items(pageResult);

        Set<Long> areaSet = new HashSet<>();
        records.stream().filter(item -> !ObjectUtils.isEmpty(item.getProvinceId())).forEach(item -> areaSet.add(item.getProvinceId()));
        records.stream().filter(item -> !ObjectUtils.isEmpty(item.getCityId())).forEach(item -> areaSet.add(item.getCityId()));
        records.stream().filter(item -> !ObjectUtils.isEmpty(item.getCountyId())).forEach(item -> areaSet.add(item.getCountyId()));
        CompletableFuture<Map<Long, AreaDTO>> areaMapFuture = CustomerXfCompletableFuture.areaMapFuture(areaFeign, null, areaSet);
        Map<Long, AreaDTO> areaMap = areaMapFuture.get();

        List<Map> newRecords = records.stream().map(item -> {
            Map newItem = writeOrgToMap(item);
            newItem.put("province", (item.getProvinceId() != null && areaMap.get(item.getProvinceId()) != null) ? areaMap.get(item.getProvinceId()).getName() : "");
            newItem.put("city", (item.getCityId() != null && areaMap.get(item.getCityId()) != null) ? areaMap.get(item.getCityId()).getName() : "");
            newItem.put("county", (item.getCountyId() != null && areaMap.get(item.getCountyId()) != null) ? areaMap.get(item.getCountyId()).getName() : "");
            newItem.put("fullAddress", newItem.get("province") + "" + newItem.get("city") + newItem.get("county") + newItem.get("address"));
            return newItem;
        }).collect(Collectors.toList());

        return Result.ok().put("data", PageResponse.<Map>builder()
                .items(newRecords)
                .pagesize(pagesize)
                .page(page)
                // 下游 PageResponse 的 pages/counts 本身可能为 null，三元表达式拆箱仍会 NPE，需双判空
                .pages(pageResult != null && pageResult.getPages() != null ? pageResult.getPages() : 0L)
                .counts(pageResult != null && pageResult.getCounts() != null ? pageResult.getCounts() : 0L)
                .build());
    }

    /**
     * 村级自提点查询（VLG-02）。自提点复用 sys_org（org_type=5），归属村可空。
     * keyword 在本地过滤（名称/地址包含），供客户端「自提点」页签复用同一搜索框。
     */
    @SneakyThrows
    @Operation(summary = "村级自提点查询")
    @GetMapping("pickups")
    public Result pickups(String keyword, Long villageId) {
        List<OrgDTO> records = orgFeign.listByVillage(OrgType.PICKUP_POINT.getType(), villageId);
        if (records == null) {
            records = Collections.emptyList();
        }
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            records = records.stream()
                    .filter(item -> (item.getName() != null && item.getName().contains(kw))
                            || (item.getAddress() != null && item.getAddress().contains(kw)))
                    .collect(Collectors.toList());
        }

        Set<Long> areaSet = new HashSet<>();
        records.forEach(item -> {
            if (!ObjectUtils.isEmpty(item.getProvinceId())) areaSet.add(item.getProvinceId());
            if (!ObjectUtils.isEmpty(item.getCityId())) areaSet.add(item.getCityId());
            if (!ObjectUtils.isEmpty(item.getCountyId())) areaSet.add(item.getCountyId());
            if (!ObjectUtils.isEmpty(item.getVillageId())) areaSet.add(item.getVillageId());
        });
        Map<Long, AreaDTO> areaMap = CustomerXfCompletableFuture.areaMapFuture(areaFeign, null, areaSet).get();

        List<Map> items = records.stream().map(item -> {
            Map newItem = writeOrgToMap(item);
            String province = areaName(areaMap, item.getProvinceId());
            String city = areaName(areaMap, item.getCityId());
            String county = areaName(areaMap, item.getCountyId());
            newItem.put("province", province);
            newItem.put("city", city);
            newItem.put("county", county);
            newItem.put("fullAddress", province + city + county + newItem.get("address"));
            return newItem;
        }).collect(Collectors.toList());

        return Result.ok().put("data", items);
    }

    private String areaName(Map<Long, AreaDTO> areaMap, Long areaId) {
        if (areaId == null || areaMap == null || areaMap.get(areaId) == null) {
            return "";
        }
        return areaMap.get(areaId).getName() == null ? "" : areaMap.get(areaId).getName();
    }

    /**
     * 把 OrgDTO 转成与旧 ORM records 同构的 Map。
     * 开启 WriteMapNullValue 保证 null 字段 key 不丢，再由 writeMapNullToEmpty 统一落为 ""。
     */
    private Map writeOrgToMap(OrgDTO org) {
        Map<String, Object> params = JSON.parseObject(JSON.toJSONString(org, JSONWriter.Feature.WriteMapNullValue));
        return writeMapNullToEmpty(params);
    }

    private Map writeMapNullToEmpty(Map params) {
        Map map = new HashMap();
        params.keySet().forEach(key -> {
            Object value = params.get(key);
            if (value != null && !StringUtils.isEmpty(value.toString())) {
                map.put(key, value);
            } else {
                map.put(key, "");
            }
        });
        return map;
    }
}
