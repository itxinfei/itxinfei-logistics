package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.EmergencyDisposalCreateDTO;
import com.itxinfei.logistics.DTO.EmergencyDisposalQueryDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OmsEmergencyDisposal;
import com.itxinfei.logistics.service.IEmergencyDisposalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应急处置（《79》卡 H-7 / MON-01，FR-91/95）
 *
 * <p>管理端经 itxinfei-logistics-web-manager 薄转发进来（oms 无独立网关路由）；
 * 操作人由 BFF 从登录态取后放在入参里，前端自报的 operatorId 不被采信。</p>
 */
@Slf4j
@RestController
@RequestMapping("/emergency/disposal")
@Tag(name = "应急处置")
public class EmergencyDisposalController {

    private final IEmergencyDisposalService emergencyDisposalService;

    public EmergencyDisposalController(IEmergencyDisposalService emergencyDisposalService) {
        this.emergencyDisposalService = emergencyDisposalService;
    }

    /**
     * 登记应急处置：冻结当时定位与货物清单快照
     */
    @Operation(summary = "登记应急处置")
    @PostMapping("")
    public Result create(@RequestBody EmergencyDisposalCreateDTO dto) {
        try {
            OmsEmergencyDisposal created = emergencyDisposalService.create(dto);
            return Result.ok().put("data", created);
        } catch (IllegalArgumentException e) {
            // 校验类错误直接回给操作人（"异常类型不合法"这种要能看懂）
            return Result.error(400, e.getMessage());
        }
    }

    /**
     * 处置单分页列表
     */
    @Operation(summary = "应急处置分页列表")
    @PostMapping("/page")
    public Result page(@RequestBody(required = false) EmergencyDisposalQueryDTO query) {
        return Result.ok().put("data", emergencyDisposalService.page(query));
    }

    /**
     * 处置单详情（追溯用）
     */
    @Operation(summary = "应急处置详情")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        OmsEmergencyDisposal detail = emergencyDisposalService.detail(id);
        return detail == null ? Result.error(400, "处置单不存在") : Result.ok().put("data", detail);
    }

    /**
     * 闭环处置：必须写处置说明，已闭环/已取消不可二次闭环
     */
    @Operation(summary = "应急处置闭环")
    @PostMapping("/{id}/close")
    public Result close(@PathVariable("id") Long id,
                        @RequestParam("handleRemark") String handleRemark,
                        @RequestParam(value = "handlerId", required = false) Long handlerId,
                        @RequestParam(value = "handlerName", required = false) String handlerName) {
        if (StringUtils.isBlank(handleRemark)) {
            return Result.error(400, "处置说明不能为空（要能还原怎么处理的）");
        }
        boolean closed = emergencyDisposalService.close(id, handleRemark, handlerId, handlerName);
        return closed ? Result.ok() : Result.error(400, "闭环失败：处置单不存在、已闭环/已取消，或并发已被他人处理");
    }
}
