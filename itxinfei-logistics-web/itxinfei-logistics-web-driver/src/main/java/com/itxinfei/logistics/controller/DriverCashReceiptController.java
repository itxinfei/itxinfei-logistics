package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.CashReceiptFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 司机端「线下现金收款」上报（C18）。
 *
 * <p>外部路径经网关：{@code /api/web-driver/business/cash-receipt/**}（StripPrefix=2）。
 * 司机只能用登录态身份上报，driverId 一律由本层覆盖，请求体里带了也不认；
 * 凭证照片先调 {@code attachment/upload} 上传文件服务拿到 URL，再随表单提交。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-25
 */
@Slf4j
@RestController
@RequestMapping("business/cash-receipt")
@RequiredArgsConstructor
@Tag(name = "司机端-线下收款")
public class DriverCashReceiptController {

    private final CashReceiptFeign cashReceiptFeign;

    @Operation(summary = "上报现金收款（凭证必传，同单幂等）")
    @PostMapping("submit")
    public Result submit(@RequestBody(required = false) Map<String, Object> body) {
        Long driverId = currentDriverId();
        if (driverId == null) {
            return Result.error(401, "登录已过期，请重新登录");
        }
        if (body == null) {
            return Result.error(400, "请求参数不能为空");
        }
        Object photoUrl = body.get("photoUrl");
        if (photoUrl == null || photoUrl.toString().isBlank()) {
            // 体验层快速失败；oms 服务层仍有同样的后端强制校验（验收①）
            return Result.error(400, "请上传收款凭证照片");
        }
        // 强制以登录态为准，防止伪造 driverId 把收款记到他人名下
        Map<String, Object> forward = new HashMap<>(body);
        forward.put("driverId", driverId);
        return cashReceiptFeign.submit(forward);
    }

    @Operation(summary = "我的收款上报记录分页（仅本人）")
    @GetMapping("my/page")
    public Result myPage(@RequestParam(value = "page", required = false) Integer page,
                         @RequestParam(value = "pageSize", required = false) Integer pageSize,
                         @RequestParam(value = "status", required = false) Integer status,
                         @RequestParam(value = "orderId", required = false) Long orderId) {
        Long driverId = currentDriverId();
        if (driverId == null) {
            return Result.error(401, "登录已过期，请重新登录");
        }
        return cashReceiptFeign.page(page, pageSize, status, orderId, driverId);
    }

    private Long currentDriverId() {
        return IdUtils.parseOrNull(RequestContext.getUserId());
    }
}
