package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.PayRefundApplyFeign;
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

import java.util.Map;

/**
 * 管理端退款申请两级审批登记态（PAY-03，《137》）—— 薄转发至 itxinfei-logistics-oms
 * {@code /pay-refund-apply/**}，网关前缀 {@code /api/manager/pay-refund}。
 *
 * <p>为什么必须经 BFF：oms 的内部数据服务不带角色鉴权，网关到 oms 也没有通用路由；
 * 授权与操作人透传统一在本 BFF 收口（{@code @SaCheckPermission} + 登录态解密后注入
 * RequestContext），前端不得直连 oms。</p>
 *
 * <p><b>登记态口径</b>（D-65 + Q-X46）：真实支付渠道挂起，本组端点只做线下登记流程，
 * 「登记线下退款」不会发起任何资金动作，界面文案一律为「线下退款已登记」。</p>
 *
 * <p>五个权限码：
 * <ul>
 *   <li>{@code order:refund} 发起 / 作废（既有按钮 21013，菜单名已改为「发起退款申请」）</li>
 *   <li>{@code order:refund:list} 列表 / 详情（25907）</li>
 *   <li>{@code order:refund:first} 初审（25908）</li>
 *   <li>{@code order:refund:final} 终审（25909）</li>
 *   <li>{@code order:refund:record} 登记线下退款（25910）</li>
 * </ul>
 * 后四条挂在订单中心下新增的「退款申请」菜单（25906）之下。角色矩阵：
 * 发起/列表＝1/6/7，初审＝1/2/6，终审＝仅 1，登记＝1/7。</p>
 */
@RestController
@RequestMapping("pay-refund")
@RequiredArgsConstructor
@Tag(name = "退款申请两级审批(PAY-03)")
public class ManagerPayRefundController {

    private final PayRefundApplyFeign payRefundApplyFeign;

    @Operation(summary = "退款申请分页（状态/订单ID/关键字/发起时间区间）")
    @GetMapping("/page")
    @SaCheckPermission("order:refund:list")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) String status,
                       @RequestParam(value = "orderId", required = false) String orderId,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "beginTime", required = false) String beginTime,
                       @RequestParam(value = "endTime", required = false) String endTime) {
        return payRefundApplyFeign.page(page, pageSize, status, orderId, keyword, beginTime, endTime);
    }

    @Operation(summary = "退款申请详情")
    @GetMapping("/{id:\\d+}")
    @SaCheckPermission("order:refund:list")
    public Result detail(@PathVariable("id") Long id) {
        return payRefundApplyFeign.detail(id);
    }

    @Operation(summary = "发起退款申请（落库为待初审）")
    @PostMapping("/submit")
    @SaCheckPermission("order:refund")
    public Result submit(@RequestBody(required = false) Map<String, Object> body) {
        return payRefundApplyFeign.submit(body);
    }

    @Operation(summary = "初审（通过转待终审 / 驳回）")
    @PostMapping("/{id:\\d+}/first")
    @SaCheckPermission("order:refund:first")
    public Result firstReview(@PathVariable("id") Long id,
                              @RequestBody(required = false) Map<String, Object> body) {
        return payRefundApplyFeign.firstReview(id, body);
    }

    @Operation(summary = "终审（通过转审批通过 / 驳回）")
    @PostMapping("/{id:\\d+}/final")
    @SaCheckPermission("order:refund:final")
    public Result finalReview(@PathVariable("id") Long id,
                              @RequestBody(required = false) Map<String, Object> body) {
        return payRefundApplyFeign.finalReview(id, body);
    }

    @Operation(summary = "作废申请（仅申请人本人）")
    @PostMapping("/{id:\\d+}/cancel")
    @SaCheckPermission("order:refund")
    public Result cancel(@PathVariable("id") Long id,
                         @RequestBody(required = false) Map<String, Object> body) {
        return payRefundApplyFeign.cancel(id, body);
    }

    @Operation(summary = "登记线下退款（仅审批通过；不调用渠道 API）")
    @PostMapping("/{id:\\d+}/record")
    @SaCheckPermission("order:refund:record")
    public Result recordOffline(@PathVariable("id") Long id,
                                @RequestBody(required = false) Map<String, Object> body) {
        return payRefundApplyFeign.recordOffline(id, body);
    }
}
