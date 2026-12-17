package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.SignConfirmRequestDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.ISignConfirmService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 签收内部端点（C2 签收跨服务补偿，BFF 专用）
 *
 * <p>{@code /internal/sign/**} 不经网关暴露（网关无此路由），仅供
 * itxinfei-logistics-web-courier 经 Feign 调用，入站凭证由 Feign 出站拦截器注入 Same-Token。</p>
 */
@Slf4j
@RestController
@RequestMapping("/internal/sign")
@Tag(name = "签收内部端点（BFF 专用）")
public class SignConfirmController {

    private final ISignConfirmService signConfirmService;

    public SignConfirmController(ISignConfirmService signConfirmService) {
        this.signConfirmService = signConfirmService;
    }

    /**
     * 签收确认（幂等）：同一 signNo 重复调用不重复写入；订单中继失败会登记补偿并由定时任务重试。
     */
    @Operation(summary = "签收确认（C2 补偿）")
    @PostMapping("/confirm")
    public Result confirm(@RequestBody SignConfirmRequestDTO request) {
        try {
            return signConfirmService.confirm(request);
        } catch (XfException e) {
            // 本地两段写失败：事务已回滚，无半成功，明确返回失败
            log.warn("[签收补偿] 本地写入被拒 signNo={}, msg={}",
                    request == null ? null : request.getSignNo(), e.getMessage());
            return Result.error(500, e.getMessage());
        } catch (Exception e) {
            log.error("[签收补偿] 签收确认异常 signNo={}",
                    request == null ? null : request.getSignNo(), e);
            return Result.error(500, "签收确认失败");
        }
    }
}
