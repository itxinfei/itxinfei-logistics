package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.util.CustomerRx;
import com.itxinfei.logistics.vo.CustomerAreaSimpleVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("common")
@Tag(name = "公共信息")
@Slf4j
public class CustomerCommonController {

    private final AreaFeign areaFeign;

    public CustomerCommonController(AreaFeign areaFeign) {
        this.areaFeign = areaFeign;
    }

    @Operation(summary = "获取行政区域简要信息列表")
    @GetMapping(value = "/area/simple")
    public Result areaSimple(@Parameter(description = "父级id，无父级为0", required = true, example = "0")
                             @RequestParam(value = "parentId") String parentId) {
        // 原写法 Long.valueOf(parentId) 遇非数字直接 NumberFormatException 打成 500；统一走 IdUtils 宽松解析，非法入参给 400
        Long parentIdValue = StringUtils.isEmpty(parentId) ? null : IdUtils.parseOrNull(parentId);
        if (!StringUtils.isEmpty(parentId) && parentIdValue == null) {
            throw new XfException("父级区划ID不合法", 400);
        }
        // Feign 直接返回裸 List，远程失败可能为 null，统一通过 CustomerRx 安全取值，避免 NPE
        List<AreaDTO> areas = CustomerRx.list(areaFeign.findAll(parentIdValue, null));
        return Result.ok().put("data", areas.stream().map(area -> {
            CustomerAreaSimpleVo vo = new CustomerAreaSimpleVo();
            if (area != null && area.getId() != null) {
                BeanUtils.copyProperties(area, vo);
                vo.setId(String.valueOf(area.getId()));
            }
            return vo;
        }).collect(Collectors.toList()));
    }
}
