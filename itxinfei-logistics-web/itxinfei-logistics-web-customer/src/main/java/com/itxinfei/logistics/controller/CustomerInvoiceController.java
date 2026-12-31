/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：客户端发票接口（批 2.2 客户对账门户）
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.BillAccess;
import com.itxinfei.logistics.component.InvoiceAccess;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.feign.InvoiceFeign;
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
 * 客户端电子发票（P0-6c）——网关前缀 /api/web-customer/invoice（去两段前缀后即本控制器路径）。
 *
 * <p>三步收口，口径对齐 {@code CustomerStatementController}：</p>
 * <ol>
 *   <li><b>列表</b>：customerId 只取当前登录会员 id（服务端解析，前端传不了别人），oms 侧 eq 收敛；</li>
 *   <li><b>详情</b>：一律先过 {@link InvoiceAccess#requireOwned(Long)}（非本人发票 403、不存在 400）；</li>
 *   <li><b>申请开票</b>：先过 {@link BillAccess#requireOwned(Long)} 确认账单属本人，再落发票（防跨账单开票）。</li>
 * </ol>
 *
 * <p>开票类型/税号/邮箱等字段由 oms 校验，BFF 只把关归属。</p>
 */
@Slf4j
@Tag(name = "客户发票")
@Controller
@RequestMapping("invoice")
public class CustomerInvoiceController {

    private final MemberIdentityResolver memberIdentityResolver;
    private final BillAccess billAccess;
    private final InvoiceAccess invoiceAccess;
    private final InvoiceFeign invoiceFeign;

    public CustomerInvoiceController(MemberIdentityResolver memberIdentityResolver,
                                     BillAccess billAccess,
                                     InvoiceAccess invoiceAccess,
                                     InvoiceFeign invoiceFeign) {
        this.memberIdentityResolver = memberIdentityResolver;
        this.billAccess = billAccess;
        this.invoiceAccess = invoiceAccess;
        this.invoiceFeign = invoiceFeign;
    }

    @Operation(summary = "我的发票列表（按登录会员收敛）")
    @ResponseBody
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "status", required = false) Integer status) {
        // 归属收口：customerId 不接受前端入参，强制为当前会员 id
        String customerId = memberIdentityResolver.requireCurrentMemberId();
        return invoiceFeign.page(page, pageSize, customerId, status);
    }

    @Operation(summary = "发票详情（含账单信息，越权 403）")
    @ResponseBody
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Map<String, Object> vo = invoiceAccess.requireOwned(id);
        return Result.ok().put("data", vo);
    }

    @Operation(summary = "申请开票（须先拥有该账单；type 1普票 2专票）")
    @ResponseBody
    @PostMapping("/apply")
    public Result apply(@RequestParam("billId") Long billId,
                        @RequestParam(value = "type", required = false) Integer type,
                        @RequestParam(value = "taxNo", required = false) String taxNo,
                        @RequestParam(value = "mailAddress", required = false) String mailAddress) {
        // 先校验账单归属，再开票：防止拿他人 billId 开到自己名下
        billAccess.requireOwned(billId);
        return invoiceFeign.apply(billId, type, taxNo, mailAddress);
    }
}
