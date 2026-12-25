package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ShareLinkFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端运单分享链接（《79》卡 H-5 / FR-109）—— 薄转发至 itxinfei-logistics-oms，
 * 网关前缀 {@code /api/manager/share-link}。
 *
 * <p>运营场景：客户来电话问"我的包裹到哪了"，客服在运单上生成一个 7 天有效的只读链接，
 * 直接发给客户/收货人，对方不登录就能看到脱敏的运单状态与时效。</p>
 *
 * <p>权限码两枚（禁用通配，否则普通角色会被 403）：
 * <ul>
 *   <li>{@code share:link:create}：生成与查看自己订单的分享链接（客服/调度）</li>
 *   <li>{@code share:link:revoke}：撤销链接（链接可能已经发错人，收窄到客服主管与管理）</li>
 * </ul></p>
 */
@RestController
@RequestMapping("share-link")
@RequiredArgsConstructor
@Tag(name = "运单分享链接")
public class ManagerShareLinkController {

    private final ShareLinkFeign shareLinkFeign;

    @Operation(summary = "生成分享链接（同订单有效链接复用）")
    @PostMapping("/create")
    @SaCheckPermission("share:link:create")
    public Result create(@RequestParam("orderId") Long orderId,
                         @RequestParam(value = "expireHours", required = false) Integer expireHours,
                         @RequestParam(value = "maxViews", required = false) Integer maxViews) {
        // 操作人取当前登录用户：撤销审计要能追到人，不让前端传；登录态串统一走 IdUtils
        Long operatorId = StpUtil.isLogin() ? IdUtils.parseOrNull(StpUtil.getLoginIdAsString()) : null;
        return Result.ok().put("data", shareLinkFeign.create(orderId, expireHours, maxViews, operatorId));
    }

    @Operation(summary = "订单分享链接列表")
    @GetMapping("/list")
    @SaCheckPermission("share:link:create")
    public Result list(@RequestParam("orderId") Long orderId) {
        return Result.ok().put("data", shareLinkFeign.list(orderId));
    }

    @Operation(summary = "撤销分享链接")
    @PostMapping("/{id}/revoke")
    @SaCheckPermission("share:link:revoke")
    public Result revoke(@PathVariable("id") Long id) {
        return shareLinkFeign.revoke(id);
    }
}
