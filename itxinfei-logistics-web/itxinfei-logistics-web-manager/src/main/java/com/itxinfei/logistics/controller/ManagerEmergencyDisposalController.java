package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.DTO.EmergencyDisposalCreateDTO;
import com.itxinfei.logistics.DTO.EmergencyDisposalQueryDTO;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.EmergencyDisposalFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端应急处置（《79》卡 H-7 / MON-01，FR-91/95）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 {@code /api/manager/emergency-disposal}。
 *
 * <p>运营场景：车辆在途故障/事故，调度在工作台登记处置单，系统冻结当时的车辆定位与
 * 装载货物清单，事后可追溯"车在哪、装了啥、谁处理的、怎么处理的"。</p>
 *
 * <p>权限码两枚（禁用通配，否则普通角色会被 403）：
 * <ul>
 *   <li>{@code emergency:disposal:create}：登记与查看（调度/客服/值班经理）</li>
 *   <li>{@code emergency:disposal:close}：闭环（要写处置结论，收窄到调度主管与经理）</li>
 * </ul></p>
 */
@RestController
@RequestMapping("emergency-disposal")
@RequiredArgsConstructor
@Tag(name = "应急处置")
public class ManagerEmergencyDisposalController {

    private final EmergencyDisposalFeign emergencyDisposalFeign;

    @Operation(summary = "登记应急处置")
    @PostMapping("/create")
    @SaCheckPermission("emergency:disposal:create")
    public Result create(@RequestBody EmergencyDisposalCreateDTO dto) {
        // 操作人取当前登录用户（不采信前端自报），留痕要能追到人
        if (StpUtil.isLogin()) {
            // 登录态串统一走 IdUtils：解析失败不写操作人，不抛 NFE
            Long operatorId = IdUtils.parseOrNull(StpUtil.getLoginIdAsString());
            if (operatorId != null) {
                dto.setOperatorId(operatorId);
            }
            Object name = StpUtil.getTokenSession().get("name");
            dto.setOperatorName(name == null ? null : String.valueOf(name));
        }
        return emergencyDisposalFeign.create(dto);
    }

    @Operation(summary = "应急处置分页列表")
    @PostMapping("/page")
    @SaCheckPermission("emergency:disposal:create")
    public Result page(@RequestBody(required = false) EmergencyDisposalQueryDTO query) {
        return emergencyDisposalFeign.page(query);
    }

    @Operation(summary = "应急处置详情")
    @GetMapping("/{id}")
    @SaCheckPermission("emergency:disposal:create")
    public Result detail(@PathVariable("id") Long id) {
        return emergencyDisposalFeign.detail(id);
    }

    @Operation(summary = "应急处置闭环")
    @PostMapping("/{id}/close")
    @SaCheckPermission("emergency:disposal:close")
    public Result close(@PathVariable("id") Long id, @RequestParam("handleRemark") String handleRemark) {
        // 登录态串统一走 IdUtils：解析失败按未登录处理，不抛 NFE
        Long handlerId = StpUtil.isLogin() ? IdUtils.parseOrNull(StpUtil.getLoginIdAsString()) : null;
        Object name = StpUtil.isLogin() ? StpUtil.getTokenSession().get("name") : null;
        return emergencyDisposalFeign.close(id, handleRemark, handlerId, name == null ? null : String.valueOf(name));
    }
}
