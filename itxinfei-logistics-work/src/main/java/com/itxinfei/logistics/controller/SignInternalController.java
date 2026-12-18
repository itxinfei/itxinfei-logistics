package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.SignApplyDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.IWorkSignCompensationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 妥投编排内部端点（C2 / SIG-006）。
 *
 * <p>供 web-courier 的快递员妥投调用：BFF 完成「读校验 + 归属判定」后，把三方状态写
 * （运单/订单/派件任务）交给本服务编排，失败由 {@code work_sign_compensation} 补偿。</p>
 *
 * <p>不经网关暴露（网关无此路由），入站凭证由调用方 Feign 出站拦截器注入 Same-Token
 * （与 itxinfei-logistics-oms 的 /order/internal/** 同口径）。</p>
 */
@Slf4j
@RestController
@RequestMapping("/internal/sign")
@Tag(name = "妥投编排内部端点（BFF 专用）")
public class SignInternalController {

    private final IWorkSignCompensationService signCompensationService;

    public SignInternalController(IWorkSignCompensationService signCompensationService) {
        this.signCompensationService = signCompensationService;
    }

    /**
     * 提交妥投编排（幂等：同一 requestNo 重复提交返回同一次结果）。
     */
    @Operation(summary = "提交妥投编排（C2/SIG-006 内部端点）")
    @PostMapping("/apply")
    public Result apply(@RequestBody(required = false) SignApplyDTO dto) {
        try {
            signCompensationService.apply(dto);
            return Result.ok();
        } catch (XfException e) {
            log.warn("妥投编排被拒: requestNo={}, code={}, msg={}",
                    dto == null ? null : dto.getRequestNo(), e.getCode(), e.getMessage());
            return Result.error(e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.error("妥投编排异常: requestNo={}", dto == null ? null : dto.getRequestNo(), e);
            return Result.error(500, "妥投编排失败");
        }
    }
}
