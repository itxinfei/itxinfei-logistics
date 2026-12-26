package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.OmsShareLink;
import com.itxinfei.logistics.service.IShareLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运单只读分享链接（《79》卡 H-5 / FR-109 CST-02）
 *
 * <p>接口分两段，权限口径不同，读代码时别看混：</p>
 * <ul>
 *   <li>{@code /share/link/**}：需要登录（管理端运营/客服生成、查看、撤销），走网关登录校验，
 *       且由 {@code UserIdentityInterceptor} 强制 userid 存在（R-oms-authz-002）；
 *       操作人取网关注入身份，不接受调用方传参；</li>
 *   <li>{@code /share/public/{token}}：<b>免登录</b>，是收件人收到的那个链接的落地接口。
 *       网关侧只放行 {@code /api/share/public/**}（见 itxinfei-logistics-gateway SaTokenConfigure），
 *       其余 /share 路径仍要登录态。</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/share")
@Tag(name = "运单分享链接")
public class ShareLinkController {

    private final IShareLinkService shareLinkService;

    public ShareLinkController(IShareLinkService shareLinkService) {
        this.shareLinkService = shareLinkService;
    }

    /**
     * 生成分享链接（同一订单有未过期有效链接时直接复用，返回 reused=true）
     */
    @Operation(summary = "生成运单分享链接")
    @PostMapping("/link")
    public Result create(@RequestParam("orderId") Long orderId,
                         @RequestParam(value = "expireHours", required = false) Integer expireHours,
                         @RequestParam(value = "maxViews", required = false) Integer maxViews) {
        // 操作人一律取网关注入的身份（userid 头），不再接受客户端传参：防伪造 created_by（R-oms-authz-002）
        Long operatorId = IdConverter.toLong(RequestContext.getUserId());
        return Result.ok().put("data", shareLinkService.createLink(orderId, expireHours, maxViews, operatorId));
    }

    /**
     * 查订单的分享链接列表
     */
    @Operation(summary = "订单分享链接列表")
    @GetMapping("/link/list")
    public Result list(@RequestParam("orderId") Long orderId) {
        return Result.ok().put("data", shareLinkService.listByOrder(orderId));
    }

    /**
     * 撤销分享链接：立刻失效，记录保留供审计
     */
    @Operation(summary = "撤销分享链接")
    @PostMapping("/link/{id}/revoke")
    public Result revoke(@PathVariable("id") Long id) {
        shareLinkService.revoke(id);
        return Result.ok();
    }

    /**
     * 免登录只读视图：token 有效期内返回脱敏运单信息，每次打开计一次浏览
     */
    @Operation(summary = "分享页只读视图（免登录）")
    @GetMapping("/public/{token}")
    public Result view(@PathVariable("token") String token) {
        try {
            return Result.ok().put("data", shareLinkService.viewByToken(token));
        } catch (IllegalArgumentException e) {
            // 失效原因要能直接展示给收件人（"链接已过期"），不能糊成 500
            return Result.error(400, e.getMessage());
        }
    }
}
