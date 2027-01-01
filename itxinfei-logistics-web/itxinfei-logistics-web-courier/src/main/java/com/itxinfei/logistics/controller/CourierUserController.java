package com.itxinfei.logistics.controller;


import com.itxinfei.logistics.DTO.AreaDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.DTO.CourierUserProfileDTO;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.user.CourierScopeFeign;
import com.itxinfei.logistics.util.CourierRx;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.stream.Collectors;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-03-19
 */
@Slf4j
@Tag(name = "用户管理")
@Controller
@RequestMapping("user")
public class CourierUserController {

    private final UserFeign userFeign;

    private final OrgFeign orgFeign;

    private final CourierScopeFeign courierScopeFeign;

    private final AreaFeign areaFeign;

    public CourierUserController(UserFeign userFeign, OrgFeign orgFeign, CourierScopeFeign courierScopeFeign, AreaFeign areaFeign) {
        this.userFeign = userFeign;
        this.orgFeign = orgFeign;
        this.courierScopeFeign = courierScopeFeign;
        this.areaFeign = areaFeign;
    }

    @SneakyThrows
    @Operation(summary = "我的信息")
    @ResponseBody
    @GetMapping("profile")
    public Result profile() {

        //  快递员id  并放入参数
        String courierId = RequestContext.getUserId();
        // 基本信息
        // 修改点：远程调用可能返回 null（fallback），统一通过 CourierRx 安全取值，避免 NPE
        // 登录态由网关注入，正常为数字；宽松解析避免极端情况下 NumberFormatException
        UserDTO user = CourierRx.data(userFeign.get(IdUtils.parseOrNull(courierId)));
        if (user == null) {
            return Result.error("用户信息不存在");
        }
        // 所属机构
        // 修改点：远程调用可能返回 null（fallback），统一通过 CourierRx 安全取值，避免 NPE
        OrgDTO org = CourierRx.data(orgFeign.get(user.getOrgId()));
        //
        // 修改点：Feign 直接返回 List 可能为 null，统一通过 CourierRx 安全取值
        List<CourierScopeDto> courierScopeDtos = CourierRx.list(courierScopeFeign.findAllCourierScope(null, user.getId().toString()));
        // 范围区划 ID 为 String，脏数据/空值跳过（原 Long.valueOf 遇 null 或非数字会 500）
        List<Long> areaIds = courierScopeDtos.stream()
                .map(item -> IdUtils.parseOrNull(item.getAreaId()))
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
        // 修改点：远程调用结果可能为 null，统一通过 CourierRx 安全取值
        List<AreaDTO> areas = CourierRx.dataList(areaFeign.findAll(null, areaIds));
        return Result.ok().put("data", CourierUserProfileDTO.builder()
                .id(user.getId().toString())
                .avatar(user.getAvatar())
                .name(user.getName())
                .phone(user.getMobile())
                .manager(org != null ? org.getName() : "")
                .areas(areas)
                .build());
    }
}
