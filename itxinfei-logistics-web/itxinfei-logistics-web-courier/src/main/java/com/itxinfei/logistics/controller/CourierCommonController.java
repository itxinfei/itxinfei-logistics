package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.util.CourierRx;
import com.itxinfei.logistics.vo.CourierAreaSimpleVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.stream.Collectors;

@RestController
@RequestMapping("common")
@Tag(name = "公共信息")
@Slf4j
public class CourierCommonController {
    @Autowired
    private AreaFeign areaFeign;

    @Operation(summary = "获取行政区域简要信息列表")
    @Parameters({
            @Parameter(name = "parentId", description = "父级id，无父级为0", required = true, example = "0")
    })
    @GetMapping(value = "area/simple")
    public Result areaSimple(@RequestParam(value = "parentId") String parentId) {
        // 原写法 Long.valueOf(parentId) 遇非数字直接 500；非法入参明确回 400
        Long parentIdValue = StringUtils.isEmpty(parentId) ? null : IdUtils.parseOrNull(parentId);
        if (!StringUtils.isEmpty(parentId) && parentIdValue == null) {
            throw new XfException("父级区划ID不合法", 400);
        }
        // 修改点：远程调用结果可能为 null，统一通过 CourierRx 安全取值，避免 NPE
        return Result.ok().put("data", CourierRx.dataList(areaFeign.findAll(parentIdValue, null)).stream().map(area -> {
            CourierAreaSimpleVo vo = new CourierAreaSimpleVo();
            if (area != null && area.getId() != null) {
                BeanUtils.copyProperties(area, vo);
                vo.setId(String.valueOf(area.getId()));
            }
            return vo;
        }).collect(Collectors.toList()));
    }

}
