/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：客户端对账单接口（FEAT-014）
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.BillAccess;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.feign.StatementFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Map;

/**
 * 客户端对账单（FEAT-014）——网关前缀 /api/web-customer/statement（去两段前缀后即本控制器路径）。
 *
 * <p>三步收口：</p>
 * <ol>
 *   <li><b>列表</b>：customerId 只取当前登录会员 id（服务端解析，前端传不了别人），oms 侧 eq 收敛；</li>
 *   <li><b>详情/确认/异议/导出</b>：一律先过 {@link BillAccess#requireOwned(Long)}（C4 Step 2.5，
 *       非本人账单 403、账单不存在 400），再做动作；</li>
 *   <li><b>不作数据加工</b>：明细/分项/差异标记全部由 oms 出，BFF 不二次计算口径。</li>
 * </ol>
 */
@Slf4j
@Tag(name = "客户对账单")
@Controller
@RequestMapping("statement")
public class CustomerStatementController {

    private final MemberIdentityResolver memberIdentityResolver;
    private final BillAccess billAccess;
    private final StatementFeign statementFeign;

    public CustomerStatementController(MemberIdentityResolver memberIdentityResolver,
                                       BillAccess billAccess,
                                       StatementFeign statementFeign) {
        this.memberIdentityResolver = memberIdentityResolver;
        this.billAccess = billAccess;
        this.statementFeign = statementFeign;
    }

    @Operation(summary = "我的对账单列表（按登录会员收敛，不含已作废）")
    @ResponseBody
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "billType", required = false) String billType) {
        // 归属收口：customerId 不接受前端入参，强制为当前会员 id
        String customerId = memberIdentityResolver.requireCurrentMemberId();
        return statementFeign.page(page, pageSize, customerId, status, billType, null);
    }

    @Operation(summary = "对账单详情（含分项/结算单明细/差异标记）")
    @ResponseBody
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Map<String, Object> vo = billAccess.requireOwned(id);
        return Result.ok().put("data", vo);
    }

    @Operation(summary = "在线确认对账单（0→1）")
    @ResponseBody
    @PostMapping("/{id}/confirm")
    public Result confirm(@PathVariable("id") Long id) {
        billAccess.requireOwned(id);
        return statementFeign.confirm(id);
    }

    @Operation(summary = "对账异议（→4争议中，原因必填）")
    @ResponseBody
    @PostMapping("/{id}/objection")
    public Result objection(@PathVariable("id") Long id,
                            @RequestParam(value = "reason", required = false) String reason) {
        billAccess.requireOwned(id);
        return statementFeign.objection(id, reason);
    }

    @Operation(summary = "对账单导出行（含差异行原因标记）")
    @ResponseBody
    @GetMapping("/{id}/export")
    public Result export(@PathVariable("id") Long id) {
        billAccess.requireOwned(id);
        return statementFeign.export(id);
    }
}
